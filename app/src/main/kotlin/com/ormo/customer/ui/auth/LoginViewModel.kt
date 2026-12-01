package com.ormo.customer.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ormo.core.Outcome
import com.ormo.customer.AppContainer
import com.ormo.data.auth.AuthRepository
import com.ormo.data.auth.SchoolDirectoryApi
import com.ormo.domain.auth.EmailDomains
import com.ormo.domain.auth.LoginFormState
import com.ormo.domain.auth.LoginMessage
import com.ormo.domain.auth.LoginFailure
import com.ormo.domain.auth.SendCodeFailure
import com.ormo.domain.auth.VerifyPurpose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUi(
    val form: LoginFormState = LoginFormState(),
    /** null = 아직 못 받음 (로딩 중이거나 실패) */
    val domains: EmailDomains? = null,
    val domainsFailed: Boolean = false,
    val showRestricted: Boolean = false,
    val reverificationEmail: String? = null,
    val sendingReverification: Boolean = false,
    val reverificationError: String? = null,
)

sealed interface LoginEvent {
    data object LoggedIn : LoginEvent
    data class Snackbar(val message: String) : LoginEvent
}

class LoginViewModel(
    private val auth: AuthRepository,
    private val schools: SchoolDirectoryApi,
    prefillEmail: String?,
    private val onSignedIn: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _ui = MutableStateFlow(LoginUi())
    val ui: StateFlow<LoginUi> = _ui.asStateFlow()

    private val events = Channel<LoginEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private var pendingPrefill: String? = prefillEmail
    private var sendReverificationJob: Job? = null

    val verification = VerificationController(
        scope = viewModelScope,
        auth = auth,
        purpose = VerifyPurpose.STUDENT_REVERIFY,
        onVerified = ::continueReverification,
        clock = clock,
    )

    init { loadDomains() }

    /** 학교 메일 도메인 목록은 서버가 준다 (D-23). 실패하면 로그인할 수 없으므로 다시 시도할 수 있게 한다. */
    fun loadDomains() {
        viewModelScope.launch {
            _ui.update { it.copy(domainsFailed = false) }
            try {
                val d = schools.fetchEmailDomains()
                _ui.update { ui ->
                    var form = ui.form
                    pendingPrefill?.let { form = form.onEmailPasted(it, d.domains) }
                    pendingPrefill = null
                    if (form.domain == null) form = form.onDomainSelected(d.default?.domain ?: "")
                    ui.copy(domains = d, form = form)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(domainsFailed = true) }
            }
        }
    }

    fun onEmailChanged(raw: String) {
        if (_ui.value.form.submitting) return
        val domains = _ui.value.domains?.domains.orEmpty()
        if ('@' !in raw && raw == _ui.value.form.emailId) return
        _ui.update {
            // 이메일 전체를 붙여 넣으면(@ 포함) 아이디와 도메인을 나눈다
            it.copy(form = if ('@' in raw) it.form.onEmailPasted(raw, domains) else it.form.onEmailChanged(raw))
        }
    }

    fun onDomainSelected(domain: String) = _ui.update { if (it.form.submitting) it else it.copy(form = it.form.onDomainSelected(domain)) }

    fun onPasswordChanged(raw: String) {
        // 값이 그대로면 무시 (키보드가 같은 값을 다시 알려 줄 때 방금 뜬 오류 문구가 지워지지 않게)
        if (_ui.value.form.submitting || raw == _ui.value.form.password) return
        _ui.update { it.copy(form = it.form.onPasswordChanged(raw)) }
    }

    fun dismissRestricted() = _ui.update { it.copy(showRestricted = false) }

    fun submit() {
        val now = clock()
        val cur = _ui.value
        if (cur.reverificationEmail != null || !cur.form.canSubmit(now)) return
        val email = cur.form.email ?: return
        _ui.update { it.copy(form = it.form.onSubmitStarted()) }
        viewModelScope.launch {
            val schoolId = cur.domains?.schoolIdOf(cur.form.domain)
            completeLogin(email, cur.form.password, schoolId)
        }
    }

    private suspend fun completeLogin(email: String, password: String, schoolId: String?, token: String? = null) {
        when (val r = auth.signIn(email, password, schoolId, verificationToken = token)) {
            is Outcome.Ok -> {
                onSignedIn(email)
                verification.reset()
                _ui.update { it.copy(form = it.form.copy(submitting = false, password = ""), reverificationEmail = null, reverificationError = null) }
                events.send(LoginEvent.LoggedIn)
            }
            is Outcome.Fail -> {
                if (r.failure == LoginFailure.ReverificationRequired) {
                    verification.reset()
                    _ui.update {
                        it.copy(
                            form = it.form.onFailure(r.failure, clock()),
                            reverificationEmail = email,
                            reverificationError = if (token != null) "다시 인증코드를 받아주세요" else null,
                        )
                    }
                    return
                }
                val failedAt = clock()
                if (token == null) delay(LOGIN_RETRY_DELAY_MS)
                verification.reset()
                _ui.update {
                    it.copy(form = it.form.onFailure(r.failure, failedAt), reverificationEmail = null, reverificationError = null)
                }
                when (_ui.value.form.message) {
                    LoginMessage.LOCKED -> events.send(LoginEvent.Snackbar("비밀번호 입력 횟수를 초과했어요"))
                    LoginMessage.RESTRICTED -> _ui.update { it.copy(showRestricted = true) }
                    LoginMessage.NETWORK -> events.send(LoginEvent.Snackbar("인터넷 연결을 확인해주세요"))
                    LoginMessage.OTHER -> events.send(LoginEvent.Snackbar("잠시 후 다시 시도해주세요"))
                    else -> Unit
                }
            }
        }
    }

    fun sendReverificationCode() {
        val current = _ui.value
        val email = current.reverificationEmail ?: return
        if (current.sendingReverification) return
        _ui.update { it.copy(sendingReverification = true, reverificationError = null) }
        sendReverificationJob = viewModelScope.launch {
            val result = auth.sendEmailCode(email, VerifyPurpose.STUDENT_REVERIFY)
            if (_ui.value.reverificationEmail != email) return@launch
            when (result) {
                is Outcome.Ok -> verification.started(result.value)
                is Outcome.Fail -> _ui.update {
                    it.copy(reverificationError = when (result.failure) {
                        SendCodeFailure.Network -> "인터넷 연결을 확인해주세요"
                        SendCodeFailure.DailyLimit -> "인증 코드 요청 횟수를 초과했어요"
                        is SendCodeFailure.TooSoon -> "잠시 후에 다시 받을 수 있어요"
                        else -> "잠시 후 다시 시도해주세요"
                    })
                }
            }
            _ui.update { it.copy(sendingReverification = false) }
        }
    }

    fun onReverificationCodeChanged(code: String) {
        _ui.value.reverificationEmail?.let { verification.onCodeChanged(code, it) }
    }

    fun resendReverificationCode() {
        _ui.value.reverificationEmail?.let(verification::resend)
    }

    fun dismissReverification() {
        if (_ui.value.form.submitting) return
        sendReverificationJob?.cancel()
        verification.reset()
        _ui.update { it.copy(form = it.form.copy(password = "", message = null), reverificationEmail = null, sendingReverification = false, reverificationError = null) }
    }

    private fun continueReverification(token: String) {
        val current = _ui.value
        val email = current.reverificationEmail ?: return
        if (current.form.submitting) return
        _ui.update { it.copy(form = it.form.onSubmitStarted()) }
        viewModelScope.launch {
            completeLogin(email, current.form.password, current.domains?.schoolIdOf(current.form.domain), token)
        }
    }

    companion object {
        private const val LOGIN_RETRY_DELAY_MS = 1_000L
        fun factory(c: AppContainer, prefillEmail: String?) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LoginViewModel(c.auth, c.schools, prefillEmail, onSignedIn = c::onSignedIn) as T
        }
    }
}

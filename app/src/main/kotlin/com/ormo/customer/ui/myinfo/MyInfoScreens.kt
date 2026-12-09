package com.ormo.customer.ui.myinfo

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import com.ormo.customer.ui.auth.LOGO_HEIGHT
import com.ormo.customer.ui.auth.LOGO_WIDTH
import com.ormo.customer.ui.auth.OrmoLogo
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.ormo.core.Outcome
import com.ormo.customer.AppContainer
import com.ormo.customer.ui.components.BottomCta
import com.ormo.customer.ui.components.ButtonKind
import com.ormo.customer.ui.components.ButtonSize
import com.ormo.customer.ui.components.FormScreen
import com.ormo.customer.ui.components.OrmoButton
import com.ormo.customer.ui.components.OrmoDialog
import com.ormo.customer.ui.components.OrmoIcons
import com.ormo.customer.ui.components.OrmoPasswordField
import com.ormo.customer.ui.components.OrmoSnackbarHost
import com.ormo.customer.ui.components.OrmoSnackbarState
import com.ormo.customer.ui.components.OrmoSwitch
import com.ormo.customer.ui.components.OrmoTopNav
import com.ormo.customer.ui.components.PasswordRuleRow
import com.ormo.customer.ui.components.SnackbarDurations
import com.ormo.customer.ui.theme.Ormo
import com.ormo.customer.ui.theme.OrmoType
import com.ormo.customer.ui.theme.Space
import com.ormo.domain.auth.ChangePasswordFormState
import com.ormo.domain.auth.PasswordFailure
import com.ormo.domain.profile.MyInfoRow
import com.ormo.domain.profile.MyInfoRules
import com.ormo.domain.profile.NotificationSwitch
import com.ormo.domain.profile.OsOffNotice
import com.ormo.domain.profile.WithdrawFailure
import com.ormo.domain.profile.WithdrawFormState
import com.ormo.domain.profile.WithdrawGate
import com.ormo.domain.profile.WithdrawRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** OS 알림이 켜져 있는가 (Android 13+ 에서는 POST_NOTIFICATIONS 허용 여부) */
fun osNotificationsGranted(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** 화면이 다시 보일 때마다(설정 앱에서 돌아올 때 포함) [block] 을 부른다 */
@Composable
private fun OnResume(block: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) block() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

// ───────────── 5.1.1 내 정보 ─────────────

class MyInfoViewModel(private val c: AppContainer) : ViewModel() {
    val profile = c.auth.profile
    private val _school = MutableStateFlow<String?>(null)
    val school: StateFlow<String?> = _school

    private val _gate = MutableStateFlow<WithdrawGate?>(null)
    val gate: StateFlow<WithdrawGate?> = _gate

    init {
        viewModelScope.launch { c.auth.refreshProfile() }
        viewModelScope.launch {
            _school.value = (c.stores.loadStores() as? Outcome.Ok)?.value?.all?.firstNotNullOfOrNull { it.schoolName }
        }
    }

    fun logout() { c.appScope.launch { c.auth.signOut() } }

    /** 탈퇴 전에 진행 중 주문을 확인한다 (5.3.2). 확인을 못 하면 막지 않고 진행 (서버가 최종 판단). */
    fun checkWithdraw(onAllowed: () -> Unit) {
        viewModelScope.launch {
            c.orders.refreshActive()
            when (val g = WithdrawRules.gate(c.orders.active.value.size)) {
                WithdrawGate.Allowed -> onAllowed()
                is WithdrawGate.Blocked -> _gate.value = g
            }
        }
    }

    fun dismissGate() { _gate.value = null }

    companion object {
        fun factory(c: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MyInfoViewModel(c) as T
        }
    }
}

/** 내 정보 (디자인 5.1.1 / Figma): 이름·이메일·학교 카드, 행 6개(주문 내역 · 비밀번호 바꾸기 · 권한 설정 · 약관 및 정책 · 로그아웃 · 탈퇴하기) */
@Composable
fun MyInfoScreen(
    vm: MyInfoViewModel,
    onBack: () -> Unit,
    onOrders: () -> Unit,
    onPassword: () -> Unit,
    onNotifications: () -> Unit,
    onLegal: () -> Unit,
    onWithdraw: () -> Unit,
    onCatalog: (() -> Unit)? = null,
) {
    val c = Ormo.colors
    val context = LocalContext.current
    val profile by vm.profile.collectAsState()
    val school by vm.school.collectAsState()
    val gate by vm.gate.collectAsState()
    var osGranted by remember { mutableStateOf(osNotificationsGranted(context)) }
    OnResume { osGranted = osNotificationsGranted(context) }
    var confirmLogout by remember { mutableStateOf(false) }
    val view = MyInfoRules.view(profile?.name, profile?.email, osGranted)

    Column(Modifier.fillMaxSize().background(c.bgDefault)) {
        OrmoTopNav(title = "내 정보", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(
                Modifier.padding(horizontal = Space.pageMargin, vertical = Space.s8).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bgLower).padding(Space.s20),
                verticalArrangement = Arrangement.spacedBy(Space.s4),
            ) {
                Text(view.name.ifEmpty { " " }, style = OrmoType.bodyXlSemibold, color = c.textPrimary)
                view.email?.let { Text(it, style = OrmoType.bodyMdRegular, color = c.textSecondary) }
                (profile?.schoolName ?: school)?.let { Text(it, style = OrmoType.bodySmRegular, color = c.textSecondary) }
            }
            Column(Modifier.padding(top = Space.s12)) {
                view.rows.forEach { row ->
                    when (row) {
                        MyInfoRow.ORDER_HISTORY -> MyInfoItem("주문 내역", onClick = onOrders)
                        MyInfoRow.CHANGE_PASSWORD -> MyInfoItem("비밀번호 바꾸기", onClick = onPassword)
                        MyInfoRow.NOTIFICATIONS -> MyInfoItem("권한 설정", description = view.notificationRow.description, onClick = onNotifications)
                        MyInfoRow.TERMS_AND_POLICY -> MyInfoItem("약관 및 정책", onClick = onLegal)
                        MyInfoRow.LOGOUT -> MyInfoItem("로그아웃", onClick = { confirmLogout = true })
                        MyInfoRow.WITHDRAW -> MyInfoItem("탈퇴하기", muted = true, onClick = { vm.checkWithdraw(onWithdraw) })
                    }
                }
                if (onCatalog != null) MyInfoItem("컴포넌트 카탈로그 (개발용)", muted = true, onClick = onCatalog)
            }
            BusinessInfoFooter()
        }
    }

    if (confirmLogout) {
        OrmoDialog(
            title = MyInfoRules.LOGOUT_CONFIRM.title,
            body = MyInfoRules.LOGOUT_CONFIRM.body,
            confirmLabel = "로그아웃",
            onConfirm = { confirmLogout = false; vm.logout() },
            dismissLabel = "취소",
            onDismiss = { confirmLogout = false },
        )
    }
    // 5.3.2 탈퇴 불가: 진행 중 주문이 있다
    (gate as? WithdrawGate.Blocked)?.let { g ->
        OrmoDialog(
            title = g.title,
            body = g.body,
            confirmLabel = "주문 보기",
            onConfirm = { vm.dismissGate(); onOrders() },
            dismissLabel = "닫기",
            onDismiss = vm::dismissGate,
        )
    }
}

/** 내 정보 맨 아래 사업자 정보 (iOS 와 같은 내용: 로고 · 상호 · 사업자등록번호·통신판매업 신고번호 · 대표 · 주소 · 저작권) */
@Composable
private fun BusinessInfoFooter() {
    val c = Ormo.colors
    val style = OrmoType.bodySmRegular
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.s24).padding(top = Space.s40, bottom = Space.s40).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        // 로고(170×72)를 회색으로, 3/4 크기로 줄여 보여준다
        Box(Modifier.size(128.dp, 54.dp).semantics { contentDescription = "ORMO" }) {
            Box(Modifier.requiredSize(LOGO_WIDTH, LOGO_HEIGHT).graphicsLayer { scaleX = 0.75f; scaleY = 0.75f; transformOrigin = TransformOrigin(0f, 0f) }) {
                OrmoLogo(tint = c.iconTertiary)
            }
        }
        Spacer(Modifier.height(Space.s16))
        Text("ORSO", style = style, color = c.textTertiary)
        Text("사업자등록번호 423-13-02948 · 통신판매업 신고번호 제2026-서울마포-3093호", style = style, color = c.textTertiary)
        Text("대표 고성민 · 대표번호 010-3065-0553", style = style, color = c.textTertiary)
        Text("서울특별시 마포구 독막로 221-35(신수동)", style = style, color = c.textTertiary)
        Spacer(Modifier.height(Space.s8))
        Text("© 2026 ORSO All rights reserved.", style = style, color = c.textTertiary)
    }
}

@Composable
private fun MyInfoItem(label: String, onClick: () -> Unit, description: String? = null, muted: Boolean = false) {
    val c = Ormo.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.s24, vertical = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Text(label, style = OrmoType.bodyMdMedium, color = if (muted) c.textTertiary else c.textPrimary)
            description?.let { Text(it, style = OrmoType.bodySmRegular, color = c.textSecondary) }
        }
        Icon(OrmoIcons.ChevronRight, null, tint = c.iconTertiary, modifier = Modifier.size(24.dp))
    }
}

// ───────────── 5.1.3 약관 및 정책 ─────────────

/** 약관 및 정책 (디자인 5.1.3): 서비스 이용약관 / 개인정보 처리방침 — 개인정보 처리방침은 앱 안에서 항상 열 수 있어야 한다 (앱스토어 심사). */
@Composable
fun LegalListScreen(onBack: () -> Unit, onOpen: (LegalPage) -> Unit) {
    val c = Ormo.colors
    Column(Modifier.fillMaxSize().background(c.bgDefault)) {
        OrmoTopNav(title = "약관 및 정책", onBack = onBack)
        LegalPage.entries.filter { it.listed }.forEach { page -> MyInfoItem(page.title, onClick = { onOpen(page) }) }
    }
}

// ───────────── 5.2.1 비밀번호 바꾸기 ─────────────

data class ChangePasswordUi(val form: ChangePasswordFormState = ChangePasswordFormState(), val submitting: Boolean = false)

class ChangePasswordViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(ChangePasswordUi())
    val ui: StateFlow<ChangePasswordUi> = _ui
    private val _messages = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val messages = kotlinx.coroutines.flow.flow { for (m in _messages) emit(m) }

    fun onCurrent(v: String) = _ui.update { it.copy(form = it.form.onCurrentChanged(v)) }
    fun onNew(v: String) = _ui.update { it.copy(form = it.form.onNewChanged(v)) }
    fun onConfirm(v: String) = _ui.update { it.copy(form = it.form.onConfirmChanged(v)) }

    /** 비밀번호 변경과 현재 기기 세션 교체가 끝나면 입력을 초기화한다. */
    fun submit() {
        val s = _ui.value
        if (!s.form.canSubmit || s.submitting) return
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            when (val r = c.auth.changePassword(s.form.current, s.form.new)) {
                is Outcome.Ok -> {
                    _ui.value = ChangePasswordUi()
                    _messages.send("비밀번호를 변경했어요")
                }
                is Outcome.Fail -> {
                    val f = r.failure
                    _ui.update {
                        it.copy(submitting = false, form = if (f == PasswordFailure.NETWORK || f == PasswordFailure.OTHER) it.form else it.form.onServerFailure(f))
                    }
                    when (f) {
                        PasswordFailure.NETWORK -> _messages.send("인터넷 연결을 확인해주세요")
                        PasswordFailure.OTHER -> _messages.send("잠시 후 다시 시도해주세요")
                        else -> Unit
                    }
                }
            }
        }
    }

    companion object {
        fun factory(c: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ChangePasswordViewModel(c) as T
        }
    }
}

/**
 * 비밀번호 바꾸기 (디자인 5.2.1 / Figma): 새 비밀번호 + 규칙 두 개(한 줄) + 새 비밀번호 확인, [변경하기].
 * Figma 에는 '현재 비밀번호' 칸이 없지만 서버가 현재 비밀번호를 확인하므로 맨 위에 둔다 (TODO(spec 5.2.1): 확인 필요).
 */
@Composable
fun ChangePasswordScreen(vm: ChangePasswordViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val f = ui.form
    val snackbar = remember { OrmoSnackbarState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.show(it, SnackbarDurations.PARTIAL_FAILURE) } }
    FormScreen(
        firstStep = true,
        title = "비밀번호를 변경해주세요",
        onBack = onBack,
        snackbar = snackbar,
        bottom = { OrmoButton("변경하기", vm::submit, Modifier.fillMaxWidth(), size = ButtonSize.XL, enabled = f.canSubmit || ui.submitting, loading = ui.submitting) },
    ) {
        OrmoPasswordField(
            value = f.current,
            onValueChange = vm::onCurrent,
            label = "현재 비밀번호",
            error = if (f.serverFailure == PasswordFailure.WRONG_CURRENT) "현재 비밀번호가 맞지 않아요" else null,
            autoFocus = true,
        )
        OrmoPasswordField(
            value = f.new,
            onValueChange = vm::onNew,
            label = "새 비밀번호",
            error = when (f.serverFailure) {
                PasswordFailure.SAME_AS_OLD -> "기존 비밀번호와 다른 비밀번호를 입력해 주세요"
                PasswordFailure.INVALID_FORMAT -> "비밀번호 규칙을 다시 확인해주세요"
                else -> null
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
            PasswordRuleRow("8자 이상", f.check.longEnough)
            PasswordRuleRow("영문과 숫자 포함", f.check.hasLetterAndDigit)
        }
        OrmoPasswordField(
            value = f.confirm,
            onValueChange = vm::onConfirm,
            label = "새 비밀번호 확인",
            error = if (f.mismatch) "비밀번호가 일치하지 않아요" else null,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (f.canSubmit) vm.submit() }),
        )
    }
}

// ───────────── 5.3.1 탈퇴 ─────────────

class WithdrawViewModel(private val c: AppContainer) : ViewModel() {
    private val _form = MutableStateFlow(WithdrawFormState())
    val form: StateFlow<WithdrawFormState> = _form
    private val _blocked = MutableStateFlow<WithdrawGate.Blocked?>(null)
    val blocked: StateFlow<WithdrawGate.Blocked?> = _blocked

    fun onPassword(v: String) = _form.update { it.onPasswordChanged(v) }

    /** [탈퇴하기]: 성공하면 계정 데이터를 정리하고 로그인 화면에서 '탈퇴가 완료됐어요' (AppNav 가 세션 종료를 보고 이동) */
    fun submit() {
        val s = _form.value
        if (!s.canSubmit) return
        _form.update { it.onSubmitStarted() }
        viewModelScope.launch {
            when (val r = c.auth.withdraw(s.password)) {
                is Outcome.Ok -> Unit
                is Outcome.Fail -> {
                    _form.update { it.onFailure(r.failure) }
                    if (r.failure == WithdrawFailure.ACTIVE_ORDERS) {
                        c.orders.refreshActive()
                        _blocked.value = WithdrawGate.Blocked(c.orders.active.value.size.coerceAtLeast(1))
                    }
                }
            }
        }
    }

    fun dismissBlocked() { _blocked.value = null }

    companion object {
        fun factory(c: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WithdrawViewModel(c) as T
        }
    }
}

/** 탈퇴 (디자인 5.3.1 / Figma): '탈퇴하기 전에 / 확인해주세요', 비밀번호 칸, 안내 세 줄, 빨간 [탈퇴하기]. 진행 중 주문이 있으면 5.3.2 다이얼로그. */
@Composable
fun WithdrawScreen(vm: WithdrawViewModel, onBack: () -> Unit, onOrders: () -> Unit) {
    val c = Ormo.colors
    val form by vm.form.collectAsState()
    val blocked by vm.blocked.collectAsState()
    FormScreen(
        firstStep = true,
        title = "탈퇴하기 전에\n확인해주세요",
        onBack = onBack,
        bottom = { OrmoButton("탈퇴하기", vm::submit, Modifier.fillMaxWidth(), kind = ButtonKind.Critical, size = ButtonSize.XL, enabled = form.canSubmit || form.submitting, loading = form.submitting) },
    ) {
        OrmoPasswordField(
            value = form.password,
            onValueChange = vm::onPassword,
            label = "비밀번호",
            error = when (form.failure) {
                WithdrawFailure.WRONG_PASSWORD -> "비밀번호가 맞지 않아요"
                WithdrawFailure.NETWORK -> "인터넷 연결을 확인해주세요"
                WithdrawFailure.OTHER -> "잠시 후 다시 시도해주세요"
                else -> null
            },
            autoFocus = true,
        )
        Column(verticalArrangement = Arrangement.spacedBy(Space.s12), modifier = Modifier.padding(top = Space.s8)) {
            listOf(
                "닉네임과 이메일은 바로 삭제돼요",
                "주문·결제 기록은 법에 따라 5년 동안 보관해요",
                "같은 이메일로 다시 가입할 수 있어요",
            ).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s8), verticalAlignment = Alignment.Top) {
                    Text("•", style = OrmoType.bodySmRegular, color = c.textTertiary)
                    Text(line, style = OrmoType.bodySmRegular, color = c.textTertiary)
                }
            }
        }
    }
    blocked?.let { g ->
        OrmoDialog(title = g.title, body = g.body, confirmLabel = "주문 보기", onConfirm = { vm.dismissBlocked(); onOrders() }, dismissLabel = "닫기", onDismiss = vm::dismissBlocked)
    }
}

// ───────────── 5.5.1 권한 설정 ─────────────

/** 휴대폰의 대략적 위치 권한이 켜져 있는가 (화면에 들어올 때마다·설정에서 돌아올 때마다 다시 확인) */
fun osLocationGranted(context: Context): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

/** 휴대폰 설정 > ORMO (위치 권한은 여기서 켠다) */
fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

class NotificationSettingsViewModel(private val c: AppContainer) : ViewModel() {
    val state = c.notificationSettings.state
    val useLocation = c.locationPreference.useLocation

    init { viewModelScope.launch { c.notificationSettings.load() } }

    fun setOs(granted: Boolean) = c.notificationSettings.setOsPermission(granted)

    /** 누르는 즉시 저장. 실패하면 그 스위치만 되돌아가고 스낵바 */
    fun toggle(s: NotificationSwitch, on: Boolean) { viewModelScope.launch { c.notificationSettings.toggle(s, on) } }

    /** 내 위치 사용: 누르는 즉시 이 기기에 저장 (서버로 보내지 않는다) */
    fun setUseLocation(on: Boolean) = c.locationPreference.set(on)

    companion object {
        fun factory(c: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = NotificationSettingsViewModel(c) as T
        }
    }
}

/**
 * 권한 설정 (디자인 5.5.1 / Figma, 이전 이름 '알림 설정'): **알림** 묶음 [주문 알림] [잠금 화면 실시간 현황], **위치** 묶음 [내 위치 사용] — 스위치는 누르는 즉시 저장, 저장 버튼 없음.
 * - 휴대폰 알림이 꺼져 있으면 위에 주황 안내 상자(누르면 휴대폰 설정 > ORMO > 알림)를 보이고 알림 스위치는 꺼진 채 비활성.
 * - 휴대폰 위치 권한이 꺼져 있으면 주황 안내 상자(→ 휴대폰 설정 > ORMO)를 보이고 '내 위치 사용'은 꺼진 채 비활성 (앱에서는 켤 수 없다). 알림 묶음은 그대로.
 * - 내 위치 사용을 끄면 매장 목록에서 거리를 숨긴다 (1.1.1 위치 꺼짐과 같다).
 */
@Composable
fun NotificationSettingsScreen(vm: NotificationSettingsViewModel, onBack: () -> Unit) {
    val c = Ormo.colors
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val useLocation by vm.useLocation.collectAsState()
    var locationGranted by remember { mutableStateOf(osLocationGranted(context)) }
    val snackbar = remember { OrmoSnackbarState() }
    OnResume {
        vm.setOs(osNotificationsGranted(context))
        locationGranted = osLocationGranted(context)
    }
    LaunchedEffect(state.failed) {
        if (state.failed != null) snackbar.show("저장하지 못했어요. 다시 시도해주세요", SnackbarDurations.PARTIAL_FAILURE)
    }
    Box(Modifier.fillMaxSize().background(c.bgDefault)) {
        Column(Modifier.fillMaxSize()) {
            OrmoTopNav(title = "권한 설정", onBack = onBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                val notices = listOfNotNull(
                    state.osOffNotice?.let { it to { openAppNotificationSettings(context) } },
                    if (!locationGranted) OsOffNotice("위치 권한이 꺼져 있어요", "매장까지 거리와 도보 시간을 보려면\n휴대폰 설정에서 위치를 켜주세요") to { openAppDetailsSettings(context) } else null,
                )
                if (notices.isNotEmpty()) {
                    // Figma Callout Wrap: 좌우 16 · 위 16 · 아래 8, 안내 상자 사이 8
                    Column(Modifier.padding(start = Space.s16, end = Space.s16, top = Space.s16, bottom = Space.s8), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                        notices.forEach { (n, open) -> WarningCallout(n.title, n.body, open) }
                    }
                }
                SettingHeader("알림")
                SettingRow("주문 알림", "음료가 준비되거나\n주문 상태가 변경되면 알려드려요", state.isOn(NotificationSwitch.ORDER_PUSH), state.isEnabled(NotificationSwitch.ORDER_PUSH)) {
                    vm.toggle(NotificationSwitch.ORDER_PUSH, it)
                }
                SettingRow("잠금 화면 실시간 현황", "주문 상태를 잠금 화면에서 확인할 수 있어요", state.isOn(NotificationSwitch.LIVE), state.isEnabled(NotificationSwitch.LIVE)) {
                    vm.toggle(NotificationSwitch.LIVE, it)
                }
                SettingHeader("위치")
                SettingRow("내 위치 사용", "매장까지 거리와 도보 시간을 보여줘요", locationGranted && useLocation, locationGranted) { vm.setUseLocation(it) }
            }
        }
        OrmoSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter), bottomOffset = Space.s32)
    }
}

/** 설정 묶음 제목 (Figma List Header): 좌우 24 · 위 16 · 아래 8, body-lg Semibold + Text/Secondary */
@Composable
private fun SettingHeader(title: String) {
    Text(
        title,
        style = OrmoType.bodyLgSemibold,
        color = Ormo.colors.textSecondary,
        modifier = Modifier.fillMaxWidth().padding(start = Space.s24, end = Space.s24, top = Space.s16, bottom = Space.s8).semantics { heading() },
    )
}

/** 주황 안내 상자 (Figma Callout · Warning): 아이콘 20 + 굵은 제목 + 안내, 누르면 휴대폰 설정 */
@Composable
private fun WarningCallout(title: String, body: String, onOpen: () -> Unit) {
    val c = Ormo.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.fillWarningWeak)
            .clickable(role = Role.Button, onClickLabel = "설정 열기", onClick = onOpen)
            .padding(horizontal = Space.s16, vertical = Space.s12),
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        Icon(com.ormo.customer.ui.components.OrmoIcons.Alert, null, tint = c.iconWarning, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
            Text(title, style = OrmoType.bodySmBold, color = c.textWarning)
            Text(body, style = OrmoType.bodySmRegular, color = c.textSecondary)
        }
    }
}

/** 설정 한 줄 (Figma List Item): 좌우 24 · 위아래 16 · 간격 12. 꺼진(비활성) 줄은 제목·설명이 모두 Text/Quaternary */
@Composable
private fun SettingRow(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val c = Ormo.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.s24, vertical = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
            Text(title, style = OrmoType.bodyMdMedium, color = if (enabled) c.textPrimary else c.textQuaternary)
            Text(body, style = OrmoType.bodySmRegular, color = if (enabled) c.textTertiary else c.textQuaternary)
        }
        OrmoSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled, contentDescription = title)
    }
}

package com.ormo.customer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.ormo.customer.ui.theme.ormoNavigationBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import com.ormo.customer.ui.theme.Ormo
import com.ormo.customer.ui.theme.OrmoType
import androidx.compose.ui.unit.dp
import com.ormo.customer.ui.theme.Space

/**
 * 입력 폼 화면의 공통 틀 (디자인 4.3): 상단 내비게이션, 제목 display-xs Semibold + Text/Primary (좌우 20, 위아래 12),
 * 폼 본문 패딩 20·칸 사이 간격 24, 맨 아래에 하단 CTA. 키보드가 올라오면 버튼이 키보드 위에 붙는다
 * ([keyboardCoversBottom] 이면 버튼은 제자리에 남고 키보드가 덮는다).
 *
 * @param snackbar 화면 위에 띄울 스낵바 (버튼 위 16)
 */
@Composable
fun FormScreen(
    title: String?,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    snackbar: OrmoSnackbarState? = null,
    /** 이 값이 바뀌면 본문을 맨 아래까지 스크롤한다 (키보드가 올라와 좁을 때 방금 뜬 오류 문구가 가려지지 않게) */
    scrollToEndKey: Any? = null,
    /** 흐름의 첫 화면(로그인·이메일·인증코드)은 Figma 에서 제목이 y=126, 쌓이는 화면(이름·비밀번호)은 y=118 에 놓인다 */
    firstStep: Boolean = false,
    bottomPadding: androidx.compose.ui.unit.Dp = Space.s32,
    /** 제목 글자 아래 → 첫 요소까지 (Figma: 첫 화면 30, 쌓이는 화면 32, 인증코드 화면 20) */
    titleGap: androidx.compose.ui.unit.Dp? = null,
    /** 하단 CTA 를 키보드 위로 올리지 않는다 (로그인 — 입력 중에는 버튼·링크가 키보드 뒤에 가려진다) */
    keyboardCoversBottom: Boolean = false,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ormo.colors
    val scroll = rememberScrollState()
    LaunchedEffect(scrollToEndKey) {
        if (scrollToEndKey != null) scroll.animateScrollTo(scroll.maxValue)
    }
    // 하단 CTA 는 화면 위에 떠 있다 (Figma 는 화면 맨 아래 absolute + 위쪽 흐림) — 입력 내용은 화면 끝까지 이어지고 끝에 CTA 높이만큼만 비운다
    var ctaHeight by remember { mutableStateOf(0.dp) }
    // 키보드가 CTA 를 덮는 동안에는 CTA 자리를 비워 둘 필요가 없다
    val ctaCovered = keyboardCoversBottom && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val tailSpace = when {
        ctaCovered -> Space.s24
        bottom != null -> ctaHeight
        else -> com.ormo.customer.ui.theme.bottomInset()
    }
    // 입력 칸 밖의 빈 곳을 누르면 포커스·키보드를 닫는다 (QA F-021). 버튼·칸이 이미 처리한 탭은 건드리지 않는다.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Box(
        modifier
            .fillMaxSize()
            .background(c.bgDefault)
            .pointerInput(Unit) { detectTapGestures { keyboard?.hide(); focusManager.clearFocus() } },
    ) {
        // 보통은 본문과 CTA 를 함께 키보드 위로 올리고, 키보드가 덮어야 하면 본문만 올린다
        Box(Modifier.fillMaxSize().then(if (keyboardCoversBottom) Modifier else Modifier.imePadding())) {
            Column(Modifier.fillMaxSize().then(if (keyboardCoversBottom) Modifier.imePadding() else Modifier)) {
                OrmoTopNav(onBack = onBack)
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(scroll)
                        .padding(horizontal = Space.s20),
                    verticalArrangement = Arrangement.Top,
                ) {
                    if (title != null) {
                        Text(
                            title,
                            style = OrmoType.displayXsSemibold,
                            color = c.textPrimary,
                            // Figma: 제목 글자 위 — 첫 화면(로그인·이메일·인증코드) 20, 쌓이는 화면 12
                            modifier = Modifier.padding(top = if (firstStep) 20.dp else 12.dp).semantics { heading() },
                        )
                        Box(Modifier.height(titleGap ?: if (firstStep) 30.dp else 32.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s24)) { content() }
                    Spacer(Modifier.height(tailSpace))
                }
            }
            if (bottom != null) {
                BottomCta(
                    Modifier.align(Alignment.BottomCenter),
                    bottomPadding = bottomPadding,
                    followsKeyboard = !keyboardCoversBottom,
                    onHeightChange = { ctaHeight = it },
                    content = bottom,
                )
            }
        }
        if (snackbar != null) {
            OrmoTopToastHost(snackbar, Modifier.align(Alignment.TopCenter))
            // 버튼 영역(하단 CTA) 위 12. 키보드가 올라오면 그 위로 (CTA 도 키보드 위에 붙으므로 같이 움직인다)
            OrmoSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding())
        }
    }
}


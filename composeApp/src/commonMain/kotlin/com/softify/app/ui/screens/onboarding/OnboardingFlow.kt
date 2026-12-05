package com.softify.app.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.ui.FlaticonIcon
import com.softify.app.ui.SoftifyIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private enum class OnboardingStep {
    Welcome,
    ImportAsk,
    Profile,
    Hello,
    Preferences,
    Done,
}

private val CurtainEasing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)
private const val CardMomentMillis = 2900L

@Composable
fun OnboardingFlow(
    initialUsername: String,
    cardNumber: String,
    onImportSpotify: (String) -> Unit,
    onScanLocalFolder: (String) -> Int,
    onComplete: (username: String, autoCrossfade: Boolean, enableDsp: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(OnboardingStep.Welcome) }
    var cutUnderWipe by remember { mutableStateOf(false) }
    var isLeavingWelcome by remember { mutableStateOf(false) }
    val curtainProgress = remember { Animatable(0f) }

    var username by remember { mutableStateOf(if (initialUsername == "Listener") "" else initialUsername) }
    var autoCrossfade by remember { mutableStateOf(true) }
    var enableDsp by remember { mutableStateOf(true) }

    val joinedText = "joined at 4 Dec 2026"

    fun startWipeFromWelcome() {
        if (isLeavingWelcome) return
        isLeavingWelcome = true
        scope.launch {
            curtainProgress.snapTo(0f)
            val anim = launch {
                curtainProgress.animateTo(CurtainTravel, tween(920, easing = CurtainEasing))
            }
            delay(410)
            cutUnderWipe = true
            step = OnboardingStep.ImportAsk
            anim.join()
            isLeavingWelcome = false
            cutUnderWipe = false
            curtainProgress.snapTo(0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OnbColors.Page),
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (cutUnderWipe) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut(tween(220)))
                }
            },
            label = "softifyOnboardingStep",
        ) { target ->
            when (target) {
                OnboardingStep.Welcome -> WelcomeStep(
                    isHiding = isLeavingWelcome,
                    onNext = ::startWipeFromWelcome,
                )
                OnboardingStep.ImportAsk -> ImportAskPage(
                    onImportSpotify = onImportSpotify,
                    onScanLocalFolder = onScanLocalFolder,
                    onContinue = { step = OnboardingStep.Profile },
                )
                OnboardingStep.Profile -> ProfilePage(
                    username = username,
                    cardNumber = cardNumber,
                    joinedText = joinedText,
                    onUsernameChange = { username = it },
                    onNext = { step = OnboardingStep.Hello },
                )
                OnboardingStep.Hello -> HelloCardStep(
                    username = username.ifBlank { "Listener" },
                    cardNumber = cardNumber,
                    joinedText = joinedText,
                    onFinished = { step = OnboardingStep.Preferences },
                )
                OnboardingStep.Preferences -> PreferencesPage(
                    autoCrossfade = autoCrossfade,
                    enableDsp = enableDsp,
                    onToggleCrossfade = { autoCrossfade = it },
                    onToggleDsp = { enableDsp = it },
                    onNext = { step = OnboardingStep.Done },
                )
                OnboardingStep.Done -> DoneStep(
                    username = username.ifBlank { "Listener" },
                    cardNumber = cardNumber,
                    joinedText = joinedText,
                    onFinished = { onComplete(username.ifBlank { "Listener" }, autoCrossfade, enableDsp) },
                )
            }
        }

        WipeCurtain(progress = { curtainProgress.value })
    }
}

@Composable
private fun WelcomeStep(
    isHiding: Boolean,
    onNext: () -> Unit,
) {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withInfiniteAnimationFrameNanos { now ->
                if (start == 0L) start = now
                seconds.floatValue = (now - start) / 1_000_000_000f
            }
        }
    }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    val leave by animateFloatAsState(
        targetValue = if (isHiding) 1f else 0f,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "welcomeLeave",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OnbColors.WelcomePage)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onNext,
            ),
    ) {
        val unit = (maxWidth.value / 390f).coerceIn(0.85f, 1.35f)
        WelcomeDots(spacing = (18f * unit).dp)
        WelcomeWords(seconds = seconds, fontSize = (54f * unit).dp, firstRowTop = maxHeight * 0.18f)

        val heroSize = min(maxWidth.value * 0.85f, 390f).dp
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(heroSize)
                .graphicsLayer { alpha = enter.value * (1f - leave) },
        ) {
            SoftifyHeroShowcase(
                seconds = seconds,
                modifier = Modifier.fillMaxSize(),
            )
            val bobA = sin(seconds.floatValue * 1.6f) * 6f * unit
            val bobB = sin(seconds.floatValue * 1.6f + PI.toFloat()) * 6f * unit
            OrbitalGlassPill(
                icon = SoftifyIcon.Equalizer,
                label = "10-Band EQ",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = (28f * unit).dp, end = (12f * unit).dp)
                    .graphicsLayer { translationY = bobA },
            )
            OrbitalGlassPill(
                icon = SoftifyIcon.Shuffle,
                label = "Auto Crossfade",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = (34f * unit).dp, start = (10f * unit).dp)
                    .graphicsLayer { translationY = bobB },
            )
        }

        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(maxHeight * 0.28f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to OnbColors.WelcomePage.copy(alpha = 0.88f),
                        1f to OnbColors.WelcomePage,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(start = 26.dp, top = 36.dp)
                .graphicsLayer {
                    alpha = enter.value * (1f - leave)
                    translationY = (1f - enter.value) * 18.dp.toPx()
                },
        ) {
            Text(
                text = "Welcome to",
                color = Color(0xFFA7A7B4),
                fontSize = (26f * unit).sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Softify",
                color = Color.White,
                fontSize = (54f * unit).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.5).sp,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 26.dp, end = 24.dp, bottom = 32.dp)
                .graphicsLayer { alpha = enter.value * (1f - leave) },
        ) {
            Text(
                text = "Let's start listening!",
                color = Color(0xFFDCDDE6),
                fontSize = (22f * unit).sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            ) {
                Text(
                    text = "Tap anywhere to continue  →",
                    color = OnbColors.Subtitle,
                    fontSize = (13f * unit).sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun OrbitalGlassPill(
    icon: SoftifyIcon,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xFF1C1D24).copy(alpha = 0.82f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            FlaticonIcon(
                icon = icon,
                contentDescription = null,
                size = 14.dp,
                tint = OnbColors.Badge,
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ImportAskPage(
    onImportSpotify: (String) -> Unit,
    onScanLocalFolder: (String) -> Int,
    onContinue: () -> Unit,
) {
    var showImportOptions by remember { mutableStateOf(false) }
    var spotifyUrl by remember { mutableStateOf("") }
    var folderPath by remember { mutableStateOf("/home/sarthak/Music") }
    var importFeedback by remember { mutableStateOf<String?>(null) }

    OnboardingShell(
        icon = SoftifyIcon.Library,
        title = "Importing music",
        subtitle = "Do you want to import playlists from Spotify or scan local audio folders before starting?",
        footer = {
            if (!showImportOptions) {
                OnbButton(label = "Yes!", primary = true, onClick = { showImportOptions = true })
                OnbButton(label = "Skip", primary = false, onClick = onContinue)
            } else {
                OnbButton(label = "Continue", primary = true, onClick = onContinue)
            }
        },
    ) {
        if (showImportOptions) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = spotifyUrl,
                    onValueChange = { spotifyUrl = it },
                    singleLine = true,
                    label = { Text("Public Spotify Playlist URL") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OnbButton(
                    label = "Import Spotify Playlist",
                    primary = true,
                    onClick = {
                        if (spotifyUrl.isNotBlank()) {
                            onImportSpotify(spotifyUrl)
                            importFeedback = "Importing Spotify playlist in background..."
                        }
                    },
                )
                OutlinedTextField(
                    value = folderPath,
                    onValueChange = { folderPath = it },
                    singleLine = true,
                    label = { Text("Local Music Folder") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OnbButton(
                    label = "Scan Local Folder",
                    primary = false,
                    onClick = {
                        val count = onScanLocalFolder(folderPath)
                        importFeedback = "Found $count local tracks."
                    },
                )
                if (importFeedback != null) {
                    Text(importFeedback!!, color = OnbColors.Subtitle, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ProfilePage(
    username: String,
    cardNumber: String,
    joinedText: String,
    onUsernameChange: (String) -> Unit,
    onNext: () -> Unit,
) {
    OnboardingShell(
        icon = SoftifyIcon.Settings,
        title = "Let's create your profile!",
        subtitle = null,
        footer = {
            Text(
                text = "Softify will never upload your personal data.",
                color = OnbColors.Muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OnbButton(
                label = "Next",
                primary = true,
                onClick = onNext,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("What's your username?", color = OnbColors.Subtitle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            OutlinedTextField(
                value = username,
                onValueChange = onUsernameChange,
                singleLine = true,
                placeholder = { Text("Username") },
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = OnbColors.Card,
                    unfocusedContainerColor = OnbColors.Card,
                    focusedBorderColor = OnbColors.Accent,
                    unfocusedBorderColor = OnbColors.CardBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            ProfileIdCard(
                username = username,
                cardNumber = cardNumber,
                joinedText = joinedText,
                silver = false,
            )
        }
    }
}

@Composable
private fun HelloCardStep(
    username: String,
    cardNumber: String,
    joinedText: String,
    onFinished: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val currentOnFinished by rememberUpdatedState(onFinished)

    var time by remember { mutableFloatStateOf(0f) }
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val confetti = remember { ConfettiBurst.create(count = 90, seed = cardNumber.hashCode()) }

    LaunchedEffect(Unit) {
        var start = 0L
        while (time * 1000f < CardMomentMillis) {
            withFrameNanos { now ->
                if (start == 0L) start = now
                time = (now - start) / 1_000_000_000f
            }
        }
        currentOnFinished()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF282934), Color(0xFF0B0C10)), radius = 1400f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished,
            )
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch { tiltX.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
                        scope.launch { tiltY.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
                    },
                ) { change, drag ->
                    change.consume()
                    scope.launch { tiltY.snapTo((tiltY.value + drag.x * 0.12f).coerceIn(-35f, 35f)) }
                    scope.launch { tiltX.snapTo((tiltX.value - drag.y * 0.12f).coerceIn(-35f, 35f)) }
                }
            },
    ) {
        val cardWidth = min(maxWidth.value * 0.86f, 410f).dp
        val cardCenterFromTop = 0.42f

        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * cardCenterFromTop)
            val far = hypot(size.width, size.height)
            val p = easeOut((time / 0.9f).coerceIn(0f, 1f))
            if (p < 1f) drawCircle(Color.White.copy(alpha = 0.10f * (1f - p)), radius = far * p, center = c)
            val ring = easeOut(((time - 0.12f) / 1.1f).coerceIn(0f, 1f))
            if (ring in 0.001f..0.999f) {
                drawCircle(
                    Color.White.copy(alpha = 0.35f * (1f - ring)),
                    radius = far * 0.75f * ring,
                    center = c,
                    style = Stroke(width = 3.dp.toPx() * (1f - ring) + 1f),
                )
            }
            confetti.draw(this, origin = c, time = time - 0.15f)
        }

        ProfileIdCard(
            username = username,
            cardNumber = cardNumber,
            joinedText = joinedText,
            silver = true,
            sheen = { 0.5f + (tiltY.value + cos(time * 1.4f) * 7f) / 45f },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (maxHeight * cardCenterFromTop - (cardWidth / IdCardAspect) / 2).coerceAtLeast(0.dp))
                .width(cardWidth)
                .graphicsLayer {
                    val enter = easeOutBack((time / 0.75f).coerceIn(0f, 1f))
                    val s = 0.6f + 0.4f * enter
                    scaleX = s
                    scaleY = s
                    alpha = (time / 0.25f).coerceIn(0f, 1f)
                    rotationZ = -7f * enter
                    rotationY = (1f - enter) * -55f + tiltY.value + cos(time * 1.4f) * 7f
                    rotationX = tiltX.value + sin(time * 1.1f) * 4f
                    cameraDistance = 14f * this.density
                },
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 28.dp, end = 28.dp, bottom = 40.dp)
                .graphicsLayer {
                    val p = easeOut(((time - 0.35f) / 0.6f).coerceIn(0f, 1f))
                    alpha = p
                    translationY = (1f - p) * 40.dp.toPx()
                },
        ) {
            Text("Hello!", color = Color.White, fontSize = 58.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
            Text("welcome to softify!", color = OnbColors.Subtitle, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PreferencesPage(
    autoCrossfade: Boolean,
    enableDsp: Boolean,
    onToggleCrossfade: (Boolean) -> Unit,
    onToggleDsp: (Boolean) -> Unit,
    onNext: () -> Unit,
) {
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withInfiniteAnimationFrameNanos { now ->
                if (start == 0L) start = now
                phase.floatValue = (now - start) / 1_000_000_000f
            }
        }
    }

    OnboardingShell(
        icon = SoftifyIcon.Equalizer,
        title = "Last one",
        subtitle = "Disable anything that you don't like",
        footer = {
            OnbButton(label = "Next", primary = true, onClick = onNext)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                color = OnbColors.Card,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, OnbColors.CardBorder, RoundedCornerShape(20.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Harmonic crossfade waveform preview
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                    ) {
                        val t = phase.floatValue
                        val count = 42
                        val step = size.width / count
                        for (i in 0 until count) {
                            val norm = i.toFloat() / count
                            val envA = (1f - norm) * abs(sin(t * 2.2f + i * 0.35f))
                            val envB = norm * abs(cos(t * 2.0f + i * 0.32f))
                            val h = (size.height * 0.8f * (envA + envB) * 0.65f).coerceAtLeast(6.dp.toPx())
                            drawRoundRect(
                                color = if (norm < 0.5f) Color.White.copy(alpha = 0.85f) else OnbColors.Accent,
                                topLeft = Offset(i * step + step * 0.25f, (size.height - h) / 2f),
                                size = Size(step * 0.45f, h),
                                cornerRadius = CornerRadius(4.dp.toPx()),
                            )
                        }
                    }
                    PreferenceSwitchRow(
                        title = "Auto Crossfade",
                        desc = "Smooth sinusoidal transition between tracks",
                        checked = autoCrossfade,
                        onCheckedChange = onToggleCrossfade,
                    )
                }
            }

            Surface(
                color = OnbColors.Card,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, OnbColors.CardBorder, RoundedCornerShape(20.dp)),
            ) {
                Box(modifier = Modifier.padding(16.dp)) {
                    PreferenceSwitchRow(
                        title = "Rust DSP & Loudness Limiter",
                        desc = "EBU R128 normalization & 10-band parametric EQ",
                        checked = enableDsp,
                        onCheckedChange = onToggleDsp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DoneStep(
    username: String,
    cardNumber: String,
    joinedText: String,
    onFinished: () -> Unit,
) {
    var time by remember { mutableFloatStateOf(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(Unit) {
        var start = 0L
        while (time * 1000f < CardMomentMillis) {
            withFrameNanos { now ->
                if (start == 0L) start = now
                time = (now - start) / 1_000_000_000f
            }
        }
        currentOnFinished()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OnbColors.Page)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished,
            ),
    ) {
        val cardWidth = min(maxWidth.value * 0.86f, 410f).dp
        Canvas(modifier = Modifier.fillMaxSize()) {
            val ring = easeOut(((time - 0.1f) / 1.0f).coerceIn(0f, 1f))
            if (ring in 0.001f..0.999f) {
                drawCircle(
                    Color.White.copy(alpha = 0.22f * (1f - ring)),
                    radius = size.width * 0.9f * ring,
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .graphicsLayer {
                        val s = easeOutBack((time / 0.5f).coerceIn(0f, 1f))
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(OnbColors.Badge),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = Color(0xFF141418), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "You're good to go",
                color = OnbColors.Subtitle,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = ((time - 0.2f) / 0.4f).coerceIn(0f, 1f) },
            )
            Spacer(Modifier.height(32.dp))
            ProfileIdCard(
                username = username,
                cardNumber = cardNumber,
                joinedText = joinedText,
                silver = true,
                sheen = { 0.3f + time / 3f },
                modifier = Modifier
                    .width(cardWidth)
                    .graphicsLayer {
                        val p = easeOutBack(((time - 0.15f) / 0.8f).coerceIn(0f, 1f))
                        translationY = (1f - p) * 280.dp.toPx()
                        alpha = ((time - 0.15f) / 0.3f).coerceIn(0f, 1f)
                        rotationZ = -6f + (1f - p) * 10f
                        rotationY = sin(time * 1.2f) * 6f
                        cameraDistance = 14f * this.density
                    },
            )
        }
    }
}

@Composable
private fun OnboardingShell(
    icon: SoftifyIcon,
    title: String,
    subtitle: String?,
    footer: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(OnbColors.Page)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(OnbColors.Badge),
                contentAlignment = Alignment.Center,
            ) {
                FlaticonIcon(icon = icon, contentDescription = title, size = 20.dp, tint = Color(0xFF141418))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    color = OnbColors.Subtitle,
                    fontSize = 14.sp,
                )
            }
            Spacer(Modifier.height(20.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                content()
            }
            Spacer(Modifier.height(12.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                footer()
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(desc, color = OnbColors.Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun OnbButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) Color(0xFF2B2D3A) else Color(0xFF1B1C24),
            contentColor = Color.White,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
    ) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

private fun easeOutBack(t: Float): Float {
    val c1 = 1.4f
    val c3 = c1 + 1f
    val x = t - 1f
    return 1f + c3 * x * x * x + c1 * x * x
}

private class ConfettiBurst private constructor(private val pieces: List<Piece>) {
    private class Piece(
        val vx: Float,
        val vy: Float,
        val spin: Float,
        val flutter: Float,
        val w: Float,
        val h: Float,
        val round: Boolean,
        val color: Color,
    )

    fun draw(scope: DrawScope, origin: Offset, time: Float) = with(scope) {
        if (time <= 0f) return@with
        val unit = size.minDimension / 400f
        val gravity = 900f * unit
        pieces.forEach { p ->
            val x = origin.x + p.vx * unit * time + sin(time * p.flutter) * 10f * unit
            val y = origin.y + p.vy * unit * time + 0.5f * gravity * time * time
            val fade = (1f - ((time - 1.9f) / 0.9f)).coerceIn(0f, 1f)
            if (fade <= 0f || y > size.height + 20f) return@forEach
            val w = p.w * unit
            val h = p.h * unit * (0.35f + 0.65f * abs(cos(time * p.flutter)))
            rotate(degrees = p.spin * time, pivot = Offset(x, y)) {
                if (p.round) {
                    drawCircle(p.color.copy(alpha = p.color.alpha * fade), radius = w / 2f, center = Offset(x, y))
                } else {
                    drawRect(
                        p.color.copy(alpha = p.color.alpha * fade),
                        topLeft = Offset(x - w / 2f, y - h / 2f),
                        size = Size(w, h),
                    )
                }
            }
        }
    }

    companion object {
        private val palette = listOf(
            Color.White,
            Color(0xFFE9EAEE),
            Color(0xFFC4C6CC),
            Color(0xFF9EA1A8),
            Color(0xFFF5F5F7),
            Color(0xFF7D8088),
        )

        fun create(count: Int, seed: Int): ConfettiBurst {
            val random = Random(seed)
            val pieces = List(count) {
                val angle = (-PI / 2 + (random.nextFloat() - 0.5f) * PI * 1.25f).toFloat()
                val speed = 260f + random.nextFloat() * 420f
                Piece(
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    spin = (random.nextFloat() - 0.5f) * 720f,
                    flutter = 4f + random.nextFloat() * 8f,
                    w = 5f + random.nextFloat() * 6f,
                    h = 3f + random.nextFloat() * 4f,
                    round = random.nextFloat() < 0.25f,
                    color = palette[random.nextInt(palette.size)],
                )
            }
            return ConfettiBurst(pieces)
        }
    }
}

package xyz.x91m0n.sne.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.AppThemeMode

@Composable
fun OnboardingScreen(
    currentTheme: AppThemeMode,
    onSelectTheme: (AppThemeMode) -> Unit,
    onFinish: () -> Unit
) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    var step by remember { mutableIntStateOf(0) }
    val totalSteps = 4

    Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(totalSteps) { idx ->
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (idx == step) 26.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (idx == step) cs.primary else cs.outline)
                        )
                    }
                }
                TextButton(onClick = onFinish) {
                    Text(stringResource(R.string.onboarding_skip), color = cs.onSurfaceVariant, fontSize = 13.sp)
                }
            }

            AnimatedContent(targetState = step, label = "onboarding_step", modifier = Modifier.weight(1f)) { currentStep ->
                when (currentStep) {
                    0 -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        OnboardingHeroSlide(
                            icon = Icons.Rounded.LockOpen,
                            tag = "OPEN SOURCE // GPLV3",
                            title = "SMART NFC EMULATOR",
                            description = stringResource(R.string.onboarding_slide0_desc)
                        )
                    }
                    1 -> Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        IconBadge(Icons.Rounded.Palette, size = 68.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.onboarding_slide1_title), color = cs.onBackground, fontFamily = visuals.displayFont, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.onboarding_slide1_subtitle), color = cs.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(14.dp))
                        AppThemeMode.entries.forEach { mode ->
                            ThemeOptionRow(mode = mode, selected = currentTheme == mode, onClick = { onSelectTheme(mode) })
                        }
                    }
                    2 -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        OnboardingHeroSlide(
                            icon = Icons.Rounded.Memory,
                            tag = "ST54 / NXP / SAMSUNG / BROADCOM",
                            title = stringResource(R.string.onboarding_slide2_title),
                            description = stringResource(R.string.onboarding_slide2_desc)
                        )
                    }
                    else -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        OnboardingHeroSlide(
                            icon = Icons.Rounded.Draw,
                            tag = "ZERO GPS DRAIN // FLP",
                            title = stringResource(R.string.onboarding_slide3_title),
                            description = stringResource(R.string.onboarding_slide3_desc)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0) {
                    OutlinedButton(onClick = { step-- }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(50.dp)) {
                        Text(stringResource(R.string.onboarding_back))
                    }
                }
                Button(
                    onClick = { if (step < totalSteps - 1) step++ else onFinish() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(if (step > 0) 2f else 1f).height(50.dp)
                ) {
                    Text(
                        text = stringResource(if (step < totalSteps - 1) R.string.onboarding_next else R.string.onboarding_start),
                        fontFamily = visuals.displayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun ThemeOptionRow(mode: AppThemeMode, selected: Boolean, onClick: () -> Unit) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.primaryContainer.copy(alpha = 0.55f) else cs.surface,
        shape = RoundedCornerShape(visuals.cardCorner),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) cs.primary else cs.outline),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick() }
    ) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(mode.label, color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(stringResource(mode.subtitleRes), color = cs.onSurfaceVariant, fontSize = 11.sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SwatchDot(Color(mode.previewBg), cs.outline)
                SwatchDot(Color(mode.previewSurface), cs.outline)
                SwatchDot(Color(mode.previewAccent), cs.outline)
            }
        }
    }
}

@Composable
private fun SwatchDot(color: Color, border: Color) {
    Surface(color = color, shape = CircleShape, border = BorderStroke(1.dp, border), modifier = Modifier.size(14.dp)) {}
}

@Composable
private fun OnboardingHeroSlide(icon: ImageVector, tag: String, title: String, description: String) {
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme
    IconBadge(icon)
    Spacer(Modifier.height(22.dp))
    Surface(color = cs.surfaceVariant, shape = RoundedCornerShape(999.dp)) {
        Text(tag, color = cs.primary, fontFamily = visuals.monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
    }
    Spacer(Modifier.height(14.dp))
    Text(title, color = cs.onBackground, fontFamily = visuals.displayFont, fontSize = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 30.sp)
    Spacer(Modifier.height(14.dp))
    Text(description, color = cs.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
}

@Composable
private fun IconBadge(icon: ImageVector, size: Dp = 86.dp) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(26.dp),
        border = BorderStroke(1.5.dp, cs.primary.copy(alpha = 0.6f)),
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(size * 0.48f))
        }
    }
}

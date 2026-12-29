package com.muify.app.ui.components

import com.muify.app.i18n.LocalStrings
import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.update.UpdatePromptPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Drag distance and fling speed that dismiss the prompt. */
private val DismissDistance = 56.dp
private val DismissFlingSpeed = 600.dp

/** How much the card fades as it is dragged toward the dismiss threshold. */
private const val DRAG_FADE = 0.28f

/**
 * Compact, gentle bottom card announcing an available Muify update.
 *
 * The whole card follows a downward or horizontal drag; upward drags are clamped so the card
 * never lifts off its resting position, a short release springs back, and dragging past the
 * distance threshold or flinging dismisses it. Taps on the Update and close buttons still win
 * because the drag detector only claims the pointer after touch slop is crossed.
 */
@Composable
fun UpdatePrompt(
    version: String,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val density = LocalDensity.current
    val distanceThresholdPx = with(density) { DismissDistance.toPx() }
    val flingThresholdPx = with(density) { DismissFlingSpeed.toPx() }
    val dragX = remember { mutableFloatStateOf(0f) }
    val dragY = remember { mutableFloatStateOf(0f) }
    val settleJob = remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val shape = RoundedCornerShape(16.dp)

    val settleBack: () -> Unit = remember(scope) {
        {
            settleJob.value?.cancel()
            settleJob.value = scope.launch {
                val start = Offset(dragX.floatValue, dragY.floatValue)
                if (start != Offset.Zero) {
                    animate(
                        Offset.VectorConverter,
                        start,
                        Offset.Zero,
                        Offset.Zero,
                        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                    ) { value, _ ->
                        dragX.floatValue = value.x
                        dragY.floatValue = value.y
                    }
                }
                dragX.floatValue = 0f
                dragY.floatValue = 0f
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = dragX.floatValue
                translationY = dragY.floatValue
                val travel = maxOf(abs(dragX.floatValue), dragY.floatValue.coerceAtLeast(0f))
                val progress = (travel / distanceThresholdPx).coerceIn(0f, 1f)
                alpha = 1f - DRAG_FADE * progress
            }
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .background(MuifyColors.Surface)
            .border(width = 1.dp, color = MuifyColors.WhiteOverlay12, shape = shape)
            .pointerInput(distanceThresholdPx, flingThresholdPx) {
                detectPromptSwipe(
                    initialOffset = { Offset(dragX.floatValue, dragY.floatValue) },
                    onDragStart = {
                        settleJob.value?.cancel()
                        settleJob.value = null
                    },
                    onDrag = { offset ->
                        dragX.floatValue = offset.x
                        dragY.floatValue = offset.y
                    },
                    onRelease = { velocityX, velocityY, released ->
                        val dismiss = released && UpdatePromptPolicy.shouldDismissSwipe(
                            offsetX = dragX.floatValue,
                            offsetY = dragY.floatValue,
                            velocityX = velocityX,
                            velocityY = velocityY,
                            distanceThresholdPx = distanceThresholdPx,
                            flingThresholdPx = flingThresholdPx,
                        )
                        if (dismiss) currentOnDismiss() else settleBack()
                    },
                )
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(strings["update_prompt.dismiss"]) {
                        currentOnDismiss()
                        true
                    },
                )
            }
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MuifyColors.GreenTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = MuifyColors.Green,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings["update_prompt.title"],
                    style = MuifyType.CardTitle,
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = strings.format("update_prompt.detail", version),
                    style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            UpdatePromptAction(onClick = onUpdate)
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = strings["update_prompt.dismiss"],
                onClick = onDismiss,
                tint = MuifyColors.TextSecondary,
                iconSize = 20.dp,
            )
        }
    }
}

/** Small filled "Update" pill with a 48dp touch target. */
@Composable
private fun UpdatePromptAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interactionSource, pressedScale = 0.95f, label = "updatePromptActionPress")
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .background(MuifyColors.Green)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = strings["update_prompt.update"],
                style = MuifyType.Button.copy(fontSize = 13.sp, letterSpacing = 0.2.sp),
                color = MuifyColors.Black,
                maxLines = 1,
            )
        }
    }
}

/**
 * Swipe-away detector for [UpdatePrompt].
 *
 * Nothing is consumed before touch slop, so child buttons keep their taps; once the drag starts
 * the pointer is consumed and the card follows it. Releasing past the distance or fling threshold
 * dismisses; anything else (including cancellation) springs the card back to rest.
 */
private suspend fun PointerInputScope.detectPromptSwipe(
    initialOffset: () -> Offset,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onRelease: (velocityX: Float, velocityY: Float, released: Boolean) -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pointerId = down.id
        val velocityTracker = VelocityTracker()
        velocityTracker.addPosition(down.uptimeMillis, down.position)
        var totalX = 0f
        var totalY = 0f
        var lastMoveTime = down.uptimeMillis
        var dragging = false
        var released = false
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) {
                    // A consumed up is a cancelled gesture, never a release.
                    released = !change.isConsumed
                    break
                }
                val dx = change.positionChange().x
                val dy = change.positionChange().y
                lastMoveTime = change.uptimeMillis
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                // A consumed move means another recognizer (e.g. a child gesture) owns the drag.
                if (change.isConsumed) break
                if (!dragging) {
                    totalX += dx
                    totalY += dy
                    if (abs(totalX) > touchSlop || abs(totalY) > touchSlop) {
                        dragging = true
                        onDragStart()
                        val base = initialOffset()
                        totalX += base.x
                        totalY += base.y
                        change.consume()
                        onDrag(dragOffset(totalX, totalY))
                    }
                } else {
                    totalX += dx
                    totalY += dy
                    change.consume()
                    onDrag(dragOffset(totalX, totalY))
                }
            }
            if (dragging) {
                if (released) {
                    // A pause before lifting is a settle, never a stale fling.
                    val recent = SystemClock.uptimeMillis() - lastMoveTime <= 140L
                    val velocity = if (recent) velocityTracker.calculateVelocity() else null
                    onRelease(velocity?.x ?: 0f, velocity?.y ?: 0f, true)
                } else {
                    onRelease(0f, 0f, false)
                }
            }
        } catch (cancelled: CancellationException) {
            if (dragging) onRelease(0f, 0f, false)
            throw cancelled
        }
    }
}

private fun dragOffset(totalX: Float, totalY: Float): Offset = Offset(
    UpdatePromptPolicy.clampDragX(totalX),
    UpdatePromptPolicy.clampDragY(totalY),
)

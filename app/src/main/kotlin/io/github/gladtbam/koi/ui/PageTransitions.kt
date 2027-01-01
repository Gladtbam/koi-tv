package io.github.gladtbam.koi.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/** 低端设备上过渡动画越短越好，只用淡入淡出。 */
private const val TRANSITION_MILLIS = 150

internal fun pageTransition(animations: Boolean): ContentTransform = if (animations) {
    fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS))
} else {
    EnterTransition.None togetherWith ExitTransition.None
}

/**
 * 换页时新旧两页同时在屏幕上淡入淡出，旧的那页一开始离开就不给读屏看到。不然新页面的标题出现后旧页面才消失，
 * TalkBack 以为标题没了，改念应用的名字。
 */
internal fun leavingPageHiddenFromScreenReader() = NavEntryDecorator<NavKey> { entry ->
    val leaving = LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.PostExit
    Box(modifier = if (leaving) Modifier.clearAndSetSemantics {} else Modifier, propagateMinConstraints = true) {
        entry.Content()
    }
}

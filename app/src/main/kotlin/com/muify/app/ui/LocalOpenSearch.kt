package com.muify.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * App-wide "open search" action. Provided once by the root so every top bar/detail/settings
 * screen can offer global search without threading callbacks through every signature.
 */
val LocalOpenSearch = staticCompositionLocalOf<((String?) -> Unit)?> { null }

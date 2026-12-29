package com.muify.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muify.app.R
import com.muify.app.ui.theme.MuifyColors

/** The cursive mu brand mark (matching the launcher icon), tinted for dark or green tiles. */
@Composable
fun MuifyBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    tint: Color = MuifyColors.Black,
) {
    Icon(
        painter = painterResource(R.drawable.ic_mu_mark),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}

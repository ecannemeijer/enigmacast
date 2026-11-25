package com.enigmacast.ui.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.glassSheen
import com.enigmacast.ui.theme.skinShape

/**
 * The large digits typed on the remote while choosing a channel by number, same look
 * on SAT-TV and IPTV live (including the OpenPLi skin).
 */
@Composable
fun NumberEntryOsd(digits: String, scrim: Color, modifier: Modifier = Modifier) {
    if (digits.isEmpty()) return
    Text(
        digits,
        color = EnigmaColors.Accent,
        fontSize = 56.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(scrim, skinShape(12.dp)).glassSheen(skinShape(12.dp))
            .padding(horizontal = 24.dp, vertical = 8.dp),
    )
}
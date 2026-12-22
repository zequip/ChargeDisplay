package com.zequi.chargedisplay

import android.content.Context
import kotlin.math.roundToInt

/** Converts dp to pixels. */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

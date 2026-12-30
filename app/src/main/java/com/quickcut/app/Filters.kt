package com.quickcut.app

import android.graphics.ColorMatrix
import androidx.media3.common.Effect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter

/** matrix = प्रीव्यू के लिए, effects = सेव होने वाले वीडियो के लिए */
class Filter(val name: String, val matrix: ColorMatrix, val effects: List<Effect>)

private fun scale(name: String, r: Float, g: Float, b: Float) = Filter(
    name,
    ColorMatrix().apply { setScale(r, g, b, 1f) },
    listOf(RgbAdjustment.Builder().setRedScale(r).setGreenScale(g).setBlueScale(b).build())
)

val FILTERS = listOf(
    Filter("Original", ColorMatrix(), emptyList()),
    Filter("B&W", ColorMatrix().apply { setSaturation(0f) }, listOf(RgbFilter.createGrayscaleFilter())),
    Filter("Vivid", ColorMatrix().apply { setSaturation(1.4f) },
        listOf(HslAdjustment.Builder().adjustSaturation(35f).build())),
    Filter("Soft", ColorMatrix().apply { setSaturation(0.65f) },
        listOf(HslAdjustment.Builder().adjustSaturation(-35f).build())),
    scale("Bright", 1.15f, 1.15f, 1.15f),
    scale("Dark", 0.75f, 0.75f, 0.75f),
    scale("Warm", 1.15f, 1f, 0.85f),
    scale("Cool", 0.85f, 1f, 1.15f),
    scale("Rose", 1.15f, 0.9f, 1.05f),
    scale("Green", 0.9f, 1.12f, 0.9f)
)

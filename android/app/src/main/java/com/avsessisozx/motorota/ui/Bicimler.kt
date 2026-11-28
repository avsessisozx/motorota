package com.avsessisozx.motorota.ui

import android.icu.util.ULocale
import com.stadiamaps.ferrostar.composeui.config.NavigationViewComponentBuilder
import com.stadiamaps.ferrostar.composeui.config.withInstructionsView
import com.stadiamaps.ferrostar.composeui.config.withProgressView
import com.stadiamaps.ferrostar.composeui.theme.DefaultNavigationUITheme
import com.stadiamaps.ferrostar.composeui.views.components.InstructionsView
import com.stadiamaps.ferrostar.composeui.views.components.TripProgressView
import com.stadiamaps.ferrostar.ui.formatters.DistanceMeasurementSystem
import com.stadiamaps.ferrostar.ui.formatters.EstimatedArrivalDateTimeFormatter
import com.stadiamaps.ferrostar.ui.formatters.LocalizedDistanceFormatter

/** Telefon dili ne olursa olsun mesafe metre/km, saat Türkçe biçimde. */
object Bicimler {
    val TR: ULocale = ULocale("tr", "TR")

    fun mesafe() = LocalizedDistanceFormatter(localeOverride = TR, distanceMeasurementSystemOverride = DistanceMeasurementSystem.SI)

    fun varis() = EstimatedArrivalDateTimeFormatter(localeOverride = TR)

    fun bilesenler(): NavigationViewComponentBuilder {
        val tema = DefaultNavigationUITheme
        return NavigationViewComponentBuilder.Default(tema)
            .withInstructionsView { modifier, ui ->
                ui.visualInstruction?.let {
                    InstructionsView(
                        instructions = it,
                        distanceToNextManeuver = ui.progress?.distanceToNextManeuver,
                        modifier = modifier,
                        distanceFormatter = mesafe(),
                        theme = tema.instructionRowTheme,
                        remainingSteps = ui.remainingSteps,
                    )
                }
            }
            .withProgressView { modifier, ui, cikis ->
                ui.progress?.let {
                    TripProgressView(
                        modifier = modifier,
                        theme = tema.tripProgressViewTheme,
                        estimatedArrivalFormatter = varis(),
                        distanceFormatter = mesafe(),
                        progress = it,
                        onTapExit = cikis,
                    )
                }
            }
    }
}

package com.avsessisozx.motorota

import android.app.Application
import com.avsessisozx.motorota.rota.BolgeDeposu
import com.avsessisozx.motorota.rota.RotaPlanlayici
import com.avsessisozx.motorota.rota.ValhallaMotoru
import com.avsessisozx.motorota.ui.AnaViewModel
import com.avsessisozx.motorota.veri.VeriYoneticisi
import com.avsessisozx.motorota.yolculuk.SesliYonlendirme
import com.avsessisozx.motorota.yolculuk.YolculukModu
import com.stadiamaps.ferrostar.composeui.notification.DefaultForegroundNotificationBuilder
import com.stadiamaps.ferrostar.core.FerrostarCore
import com.stadiamaps.ferrostar.core.http.OkHttpClientProvider.Companion.toOkHttpClientProvider
import com.stadiamaps.ferrostar.core.location.AndroidLocationProvider
import com.stadiamaps.ferrostar.core.location.NavigationLocationProvider
import com.stadiamaps.ferrostar.core.location.SimulatedLocationProvider
import com.stadiamaps.ferrostar.core.service.FerrostarForegroundServiceManager
import okhttp3.OkHttpClient
import uniffi.ferrostar.CourseFiltering
import uniffi.ferrostar.NavigationControllerConfig
import uniffi.ferrostar.RouteDeviationTracking
import uniffi.ferrostar.WaypointAdvanceMode
import uniffi.ferrostar.stepAdvanceDistanceEntryAndExit
import uniffi.ferrostar.stepAdvanceDistanceToEndOfStep

/** Uygulama geneli nesneler (basit bağımlılık kabı). */
class MotoRota : Application() {
    companion object {
        @Volatile
        var uygulama: MotoRota? = null
            private set
    }

    lateinit var ayarlar: Ayarlar
        private set
    lateinit var bolgeler: BolgeDeposu
        private set
    lateinit var silinenYollar: com.avsessisozx.motorota.rota.SilinenYollar
        private set
    lateinit var yolculuk: YolculukModu
        private set
    lateinit var ses: SesliYonlendirme
        private set

    override fun onCreate() {
        super.onCreate()
        uygulama = this
        Gunluk.kur(this)
        Gunluk.i("Uygulama", "MotoRota ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SURUM}) başladı")
        ayarlar = Ayarlar(this)
        bolgeler = BolgeDeposu(this)
        silinenYollar = com.avsessisozx.motorota.rota.SilinenYollar(this)
        yolculuk = YolculukModu(this)
        yolculuk.kalintiTemizle()
        ses = SesliYonlendirme(this)
        ses.baslat()
    }

    private var _motor: ValhallaMotoru? = null

    /** Valhalla motoru; veri değişince [motoruSifirla] ile yeniden açılır. */
    @Synchronized
    fun motor(): ValhallaMotoru =
        _motor ?: ValhallaMotoru(this, VeriYoneticisi.dosya(this, "rota.tar")).also { _motor = it }

    @Synchronized
    fun motoruSifirla() {
        _motor?.kapat()
        _motor = null
    }

    @Synchronized
    fun motorSonIstek(): String? = _motor?.sonIstek

    val simulasyon by lazy { SimulatedLocationProvider(warpFactor = 1u) }

    val konumSaglayici by lazy {
        NavigationLocationProvider(liveProviding = AndroidLocationProvider(this), simulatedProvider = simulasyon)
    }

    val planlayici by lazy { RotaPlanlayici({ motor() }, ayarlar, bolgeler, silinenYollar) }

    val ferrostar: FerrostarCore by lazy {
        val config =
            NavigationControllerConfig(
                WaypointAdvanceMode.WaypointWithinRange(100.0),
                stepAdvanceDistanceEntryAndExit(30u, 5u, 32u),
                stepAdvanceDistanceToEndOfStep(10u, 32u),
                RouteDeviationTracking.StaticThreshold(15U, 50.0),
                CourseFiltering.SNAP_TO_ROUTE,
            )
        FerrostarCore(
            customRouteProvider = planlayici.saglayici,
            httpClient = OkHttpClient().toOkHttpClientProvider(),
            locationProvider = konumSaglayici,
            navigationControllerConfig = config,
            foregroundServiceManager =
                FerrostarForegroundServiceManager(
                    this,
                    DefaultForegroundNotificationBuilder(
                        this,
                        estimatedArrivalFormatter = com.avsessisozx.motorota.ui.Bicimler.varis(),
                        distanceFormatter = com.avsessisozx.motorota.ui.Bicimler.mesafe(),
                    ),
                ),
        ).also { it.spokenInstructionObserver = ses }
    }

    val viewModel: AnaViewModel by lazy { AnaViewModel(this) }
}

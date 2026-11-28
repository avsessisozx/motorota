package com.avsessisozx.motorota.harita

import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationMapState

/** Haritanın çalışma anı durumuna erişim (yol silme ve emülatör testleri için). */
object HaritaKancasi {
    @Volatile var durum: NavigationMapState? = null
        set(v) {
            field = v
            if (v != null) acilisMs = android.os.SystemClock.elapsedRealtime()
        }

    @Volatile var acilisMs: Long = 0
        private set

    /**
     * MapLibre, çizici hazır olmadan queryRenderedFeatures çağrılırsa yerel kodda çöküyor
     * (MapRenderer::actor null). Harita açıldıktan birkaç saniye sonra sorgu güvenlidir.
     */
    fun sorguGuvenli(): Boolean =
        durum?.cameraState?.projection != null && android.os.SystemClock.elapsedRealtime() - acilisMs > 4000
}

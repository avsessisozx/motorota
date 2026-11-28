package com.avsessisozx.motorota.harita

import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationMapState

/** Haritanın çalışma anı durumuna erişim (yol silme ve emülatör testleri için). */
object HaritaKancasi {
    @Volatile var durum: NavigationMapState? = null
}

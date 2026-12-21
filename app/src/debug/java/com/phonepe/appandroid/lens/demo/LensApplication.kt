package com.phonepe.appandroid.lens.demo

import android.app.Application
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry

class LensApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LensFeatureRegistry.register(SampleCounterFeature())
        Lens.start(this)
    }
}

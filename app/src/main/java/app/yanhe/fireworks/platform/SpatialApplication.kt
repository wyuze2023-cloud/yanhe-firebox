package app.yanhe.fireworks.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import app.yanhe.fireworks.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}

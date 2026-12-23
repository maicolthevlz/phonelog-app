package com.phonelogapp

import android.app.Application
import com.facebook.react.PackageList
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.ReactNativeApplicationEntryPoint.loadReactNative
import com.facebook.react.defaults.DefaultReactHost.getDefaultReactHost
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.PhoneLogCollectorPackage
import com.phonelogapp.collector.work.CaptureWorker
import com.phonelogapp.collector.work.LoopAlertWorker

class MainApplication : Application(), ReactApplication {

  override val reactHost: ReactHost by lazy {
    getDefaultReactHost(
      context = applicationContext,
      packageList =
        PackageList(this).packages.apply {
          // El colector vive en esta app (no es una librería): se registra a mano.
          add(PhoneLogCollectorPackage())
        },
    )
  }

  override fun onCreate() {
    super.onCreate()
    loadReactNative(this)

    // Observación periódica en segundo plano (bloque 9).
    //
    // Se consulta la preferencia antes de programar: `schedule` usa
    // `ExistingPeriodicWorkPolicy.KEEP`, que es idempotente, pero si el usuario desactivó la
    // observación, programarla en cada arranque la resucitaría a su espalda.
    //
    // Solo lee `SharedPreferences`: no se abre la base de datos ni se captura aquí. El
    // arranque del proceso no es el sitio para trabajo de disco.
    val preferences = CapturePreferences(this)
    // Antes de aceptar el aviso de la presentación no se programa nada.
    if (preferences.onboardingDone() && preferences.backgroundCaptureEnabled()) {
      CaptureWorker.schedule(this, preferences.intervalHours())
    }
    // Aviso de bucles: solo si el usuario lo encendió. KEEP hace que reprogramar sea inofensivo.
    if (preferences.loopAlertsEnabled()) {
      LoopAlertWorker.schedule(this)
    }
  }
}

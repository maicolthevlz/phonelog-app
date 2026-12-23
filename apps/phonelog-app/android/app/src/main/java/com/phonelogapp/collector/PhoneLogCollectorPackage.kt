package com.phonelogapp.collector

import com.facebook.react.ReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.uimanager.ViewManager

/**
 * Registro manual del colector.
 *
 * No se usa autolinking porque el módulo vive en la propia app (no es una librería
 * publicada): `MainApplication` añade este paquete a la lista de React Native.
 */
class PhoneLogCollectorPackage : ReactPackage {

    override fun createNativeModules(reactContext: ReactApplicationContext): List<NativeModule> =
        listOf(PhoneLogCollectorModule(reactContext), com.phonelogapp.expansion.ExpansionModule(reactContext))

    override fun createViewManagers(reactContext: ReactApplicationContext): List<ViewManager<*, *>> =
        emptyList()
}

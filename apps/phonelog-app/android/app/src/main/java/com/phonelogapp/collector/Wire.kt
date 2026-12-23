package com.phonelogapp.collector

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.WritableArray
import com.facebook.react.bridge.WritableMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Conversión explícita de `org.json` a los tipos que entiende el puente de React Native.
 *
 * El contrato con el cliente es JSON porque el mismo formato es el que guarda el
 * almacén, el que exporta el bundle y el que ingiere el workbench: un solo formato, cero
 * conversiones (ADR-0003). Esta capa solo lo traduce a `WritableMap`/`WritableArray`
 * para no depender de conversiones implícitas del puente.
 *
 * Los enteros grandes (`Long`) viajan como `double`: los tamaños en bytes manejados
 * aquí (≤ 2^53) no pierden precisión.
 */
internal fun JSONObject.toWritableMap(): WritableMap {
    val map = Arguments.createMap()
    val keys = keys()
    while (keys.hasNext()) {
        val key = keys.next()
        when (val value = get(key)) {
            null, JSONObject.NULL -> map.putNull(key)
            is Boolean -> map.putBoolean(key, value)
            is Int -> map.putInt(key, value)
            is Long -> map.putDouble(key, value.toDouble())
            is Double -> map.putDouble(key, value)
            is JSONObject -> map.putMap(key, value.toWritableMap())
            is JSONArray -> map.putArray(key, value.toWritableArray())
            else -> map.putString(key, value.toString())
        }
    }
    return map
}

internal fun JSONArray.toWritableArray(): WritableArray {
    val array = Arguments.createArray()
    for (index in 0 until length()) {
        when (val value = get(index)) {
            null, JSONObject.NULL -> array.pushNull()
            is Boolean -> array.pushBoolean(value)
            is Int -> array.pushInt(value)
            is Long -> array.pushDouble(value.toDouble())
            is Double -> array.pushDouble(value)
            is JSONObject -> array.pushMap(value.toWritableMap())
            is JSONArray -> array.pushArray(value.toWritableArray())
            else -> array.pushString(value.toString())
        }
    }
    return array
}

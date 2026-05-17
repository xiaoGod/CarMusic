package com.xiao.cardmusic.ui

import android.content.Context
import android.util.Log
import java.lang.reflect.Proxy

class CarUxRestrictionMonitor(
    private val context: Context,
    private val onRestrictionChanged: (Boolean) -> Unit,
) {
    private var car: Any? = null
    private var manager: Any? = null
    private var listener: Any? = null

    fun start() {
        runCatching {
            val carClass = Class.forName("android.car.Car")
            val serviceName = carClass.getField("CAR_UX_RESTRICTION_SERVICE").get(null) as String
            val createdCar = carClass.getMethod("createCar", Context::class.java).invoke(null, context.applicationContext)
            val restrictionManager = carClass.getMethod("getCarManager", String::class.java)
                .invoke(createdCar, serviceName)
            val listenerClass = Class.forName(
                "android.car.drivingstate.CarUxRestrictionsManager\$OnUxRestrictionsChangedListener",
            )
            val proxy = Proxy.newProxyInstance(
                listenerClass.classLoader,
                arrayOf(listenerClass),
            ) { _, method, args ->
                if (method.name == "onUxRestrictionsChanged") {
                    val restricted = args?.firstOrNull()?.let(::requiresDistractionOptimization) ?: false
                    onRestrictionChanged(restricted)
                }
                null
            }
            restrictionManager.javaClass.getMethod("registerListener", listenerClass).invoke(restrictionManager, proxy)
            car = createdCar
            manager = restrictionManager
            listener = proxy
        }.onFailure { error ->
            Log.d(TAG, "Car UX restrictions unavailable; using unrestricted UI", error)
            onRestrictionChanged(false)
        }
    }

    fun stop() {
        runCatching {
            val currentManager = manager ?: return@runCatching
            val currentListener = listener ?: return@runCatching
            val listenerClass = Class.forName(
                "android.car.drivingstate.CarUxRestrictionsManager\$OnUxRestrictionsChangedListener",
            )
            currentManager.javaClass.getMethod("unregisterListener", listenerClass).invoke(currentManager, currentListener)
        }
        runCatching {
            car?.javaClass?.getMethod("disconnect")?.invoke(car)
        }
        car = null
        manager = null
        listener = null
    }

    private fun requiresDistractionOptimization(restrictions: Any): Boolean {
        return runCatching {
            restrictions.javaClass.getMethod("isRequiresDistractionOptimization").invoke(restrictions) as Boolean
        }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "CarUxRestrictionMonitor"
    }
}

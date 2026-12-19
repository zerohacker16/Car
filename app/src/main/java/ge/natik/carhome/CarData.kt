package ge.natik.carhome

import android.content.Context
import java.lang.reflect.Method

/**
 * Данные машины через стандартный API Android Automotive (android.car).
 * Вызывается через рефлексию: если прошивка не на Android Automotive или
 * не пускает сторонние приложения, просто вернётся null и в карточке будет «—».
 */
class CarData(private val ctx: Context) {

    private var car: Any? = null
    private var mgr: Any? = null
    private var getFloat: Method? = null

    var available = false
        private set

    fun connect() {
        if (mgr != null) return
        try {
            val carCls = Class.forName("android.car.Car")
            val c = carCls.getMethod("createCar", Context::class.java).invoke(null, ctx) ?: return
            car = c
            try {
                val connected = carCls.getMethod("isConnected").invoke(c) as Boolean
                if (!connected) carCls.getMethod("connect").invoke(c)
            } catch (t: Throwable) { }
            val m = carCls.getMethod("getCarManager", String::class.java).invoke(c, "property") ?: return
            mgr = m
            getFloat = m.javaClass.getMethod(
                "getFloatProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            available = true
        } catch (t: Throwable) {
            available = false
        }
    }

    fun float(prop: Int): Float? = try {
        getFloat?.invoke(mgr, prop, 0) as? Float
    } catch (t: Throwable) {
        null
    }

    fun disconnect() {
        try { car?.javaClass?.getMethod("disconnect")?.invoke(car) } catch (t: Throwable) { }
    }

    companion object {
        // Стандартные VehiclePropertyIds
        const val FUEL_CAPACITY = 291504388   // INFO_FUEL_CAPACITY, мл
        const val ODOMETER = 291504644        // PERF_ODOMETER, км
        const val FUEL_LEVEL = 291504903      // FUEL_LEVEL, мл
        const val RANGE_REMAINING = 291504904 // RANGE_REMAINING, м
        const val OUTSIDE_TEMP = 291505923    // ENV_OUTSIDE_TEMPERATURE, °C
    }
}

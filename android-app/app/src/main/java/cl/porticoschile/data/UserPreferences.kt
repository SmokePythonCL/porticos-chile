package cl.porticoschile.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import cl.porticoschile.core.LatLon
import cl.porticoschile.core.Payer
import cl.porticoschile.core.VehicleClass
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

val CHILE: ZoneId = ZoneId.of("America/Santiago")

data class VehicleConfig(
    val vehicle: VehicleClass = VehicleClass.CAR,
    val hasTag: Boolean = true,
    val kmPerLiter: Float = 14f,
    val fuelPrice: Int = 1320,
) {
    val payer get() = Payer(vehicle, hasTag)
}

data class Place(val name: String, val details: String, val lat: Double, val lon: Double) {
    val point get() = LatLon(lat, lon)
}

/** Aspecto del mapa, aparte del resto de la app. */
enum class MapTheme(val label: String) { SYSTEM("Como el teléfono"), LIGHT("Claro"), DARK("Oscuro") }

enum class Favorite(val key: String, val label: String) { HOME("home", "Casa"), WORK("work", "Trabajo") }

data class Expense(val id: String, val timestamp: Long, val highway: String, val gantry: String, val amount: Int) {
    val month: YearMonth get() = YearMonth.from(Instant.ofEpochMilli(timestamp).atZone(CHILE))
}

/** Conserva las claves de la versión 1 para no perder vehículo, favoritos ni gastos ya guardados. */
class UserPreferences private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("user_prefs", Context.MODE_PRIVATE)

    private val _vehicle = MutableStateFlow(readVehicle())
    val vehicle: StateFlow<VehicleConfig> = _vehicle

    private val _expenses = MutableStateFlow(readExpenses())
    val expenses: StateFlow<List<Expense>> = _expenses

    private val _favorites = MutableStateFlow(readFavorites())
    val favorites: StateFlow<Map<Favorite, Place>> = _favorites

    private val _mapTheme = MutableStateFlow(MapTheme.entries.firstOrNull { it.name == prefs.getString("map_theme", null) } ?: MapTheme.SYSTEM)
    val mapTheme: StateFlow<MapTheme> = _mapTheme

    fun saveMapTheme(theme: MapTheme) {
        prefs.edit { putString("map_theme", theme.name) }
        _mapTheme.value = theme
    }

    fun saveVehicle(config: VehicleConfig) {
        prefs.edit {
            putInt("veh_cat", CATEGORY.getValue(config.vehicle))
            putBoolean("veh_tag", config.hasTag)
            putFloat("veh_eff", config.kmPerLiter)
            putInt("veh_fuel_price", config.fuelPrice)
        }
        _vehicle.value = config
    }

    fun saveFavorite(kind: Favorite, place: Place) {
        prefs.edit {
            putString("fav_${kind.key}_name", place.name)
            putString("fav_${kind.key}_details", place.details)
            putString("fav_${kind.key}_lat", place.lat.toString())
            putString("fav_${kind.key}_lon", place.lon.toString())
        }
        _favorites.value = readFavorites()
    }

    /** Inserta o actualiza: el tramo AVO cambia de monto a medida que avanza el viaje. */
    @Synchronized
    fun saveExpense(expense: Expense) {
        if (expense in _expenses.value) return
        val list = _expenses.value.filter { it.id != expense.id } + expense
        val array = JSONArray()
        list.forEach {
            array.put(JSONObject().put("id", it.id).put("t", it.timestamp).put("h", it.highway).put("g", it.gantry).put("a", it.amount))
        }
        prefs.edit { putString("toll_records_json", array.toString()) }
        _expenses.value = list
    }

    private fun readVehicle() = VehicleConfig(
        vehicle = CATEGORY.entries.firstOrNull { it.value == prefs.getInt("veh_cat", 1) }?.key ?: VehicleClass.CAR,
        hasTag = prefs.getBoolean("veh_tag", true),
        kmPerLiter = prefs.getFloat("veh_eff", 14f),
        fuelPrice = prefs.getInt("veh_fuel_price", 1320),
    )

    private fun readFavorites() = Favorite.entries.mapNotNull { f ->
        val lat = prefs.getString("fav_${f.key}_lat", null)?.toDoubleOrNull() ?: return@mapNotNull null
        val lon = prefs.getString("fav_${f.key}_lon", null)?.toDoubleOrNull() ?: return@mapNotNull null
        f to Place(prefs.getString("fav_${f.key}_name", null) ?: f.label, prefs.getString("fav_${f.key}_details", null).orEmpty(), lat, lon)
    }.toMap()

    private fun readExpenses(): List<Expense> {
        val text = prefs.getString("toll_records_json", null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                Expense(o.optString("id").ifEmpty { "v1-$i" }, o.getLong("t"), o.getString("h"), o.getString("g"), o.getInt("a"))
            }
        } catch (e: JSONException) {
            // La app debe abrir igual; el texto ilegible se aparta para no sobrescribirlo
            Log.e("UserPreferences", "Gastos ilegibles", e)
            prefs.edit { putString("toll_records_json_ilegible", text) }
            emptyList()
        }
    }

    companion object {
        private val CATEGORY = mapOf(VehicleClass.CAR to 1, VehicleClass.HEAVY to 2, VehicleClass.TRAILER to 3, VehicleClass.MOTO to 4)

        @Volatile private var instance: UserPreferences? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: UserPreferences(context.applicationContext).also { instance = it }
        }
    }
}

package cl.porticoschile.data

import android.content.Context
import cl.porticoschile.core.Catalog

object TollCatalog {
    @Volatile private var catalog: Catalog? = null

    /** Lee ~150 KB la primera vez: llamar fuera del hilo principal cuando se pueda. */
    fun get(context: Context): Catalog = catalog ?: synchronized(this) {
        catalog ?: Catalog.parse(context.applicationContext.assets.open("catalog.json").bufferedReader().use { it.readText() })
            .also { catalog = it }
    }
}

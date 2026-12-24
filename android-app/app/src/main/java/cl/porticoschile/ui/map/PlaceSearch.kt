package cl.porticoschile.ui.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.data.Favorite
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.SearchTarget

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceSearch(vm: MainViewModel, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val search by vm.search.collectAsStateWithLifecycle()
    val map by vm.map.collectAsStateWithLifecycle()
    val favorites by vm.prefs.favorites.collectAsStateWithLifecycle()
    val origin = search.target == SearchTarget.ORIGIN

    Box(modifier, contentAlignment = Alignment.TopCenter) {
        SearchBar(
            windowInsets = WindowInsets(0),
            expanded = search.open,
            onExpandedChange = { if (it) vm.openSearch(SearchTarget.DESTINATION) else vm.closeSearch() },
            modifier = if (search.open) Modifier else Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            inputField = {
                SearchBarDefaults.InputField(
                    query = if (search.open) search.query else map.destination?.name.orEmpty(),
                    onQueryChange = vm::onQuery,
                    onSearch = { search.results.firstOrNull()?.let(vm::pick) },
                    expanded = search.open,
                    onExpandedChange = { if (it && !search.open) vm.openSearch(SearchTarget.DESTINATION) },
                    placeholder = { Text(if (origin) "¿Desde dónde sales?" else "¿A dónde vas?") },
                    leadingIcon = {
                        if (search.open) IconButton(vm::closeSearch) { Icon(Icons.AutoMirrored.Default.ArrowBack, "Volver al mapa") }
                        else Icon(Icons.Default.Search, null)
                    },
                    trailingIcon = {
                        when {
                            search.open && search.query.isNotEmpty() -> IconButton({ vm.onQuery("") }) { Icon(Icons.Default.Close, "Borrar texto") }
                            search.open -> Unit
                            map.destination != null -> IconButton(vm::clearRoute) { Icon(Icons.Default.Close, "Quitar destino") }
                            else -> IconButton(onSettings) { Icon(Icons.Default.Settings, "Ajustes") }
                        }
                    },
                )
            },
        ) {
            if (search.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn {
                if (origin) item { Row(Icons.Default.MyLocation, "Mi ubicación", "") { vm.pick(null) } }
                if (search.query.isBlank()) {
                    favorites.forEach { (kind, place) ->
                        item { Row(if (kind == Favorite.HOME) Icons.Default.Home else Icons.Default.Work, kind.label, place.name) { vm.pick(place) } }
                    }
                    if (favorites.isEmpty() && !origin) item {
                        Row(Icons.Outlined.Place, "Guarda tu casa y tu trabajo", "Busca la dirección y márcala desde el resultado", null)
                    }
                }
                items(search.results) { p -> Row(Icons.Outlined.Place, p.name, p.details) { vm.pick(p) } }
                if (search.searched && search.results.isEmpty()) item {
                    Row(Icons.Default.Search, "No encontré esa dirección", "Prueba agregando la comuna, o mantén presionado el mapa", null)
                }
            }
        }
    }
}

@Composable
private fun Row(icon: ImageVector, title: String, details: String, onClick: (() -> Unit)?) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = if (details.isEmpty()) null else ({ Text(details) }),
    leadingContent = { Icon(icon, null) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
)

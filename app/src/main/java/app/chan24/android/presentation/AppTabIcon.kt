package app.chan24.android.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.chan24.android.domain.AppTab

@Composable
fun AppTabIcon(tab: AppTab, modifier: Modifier = Modifier) {
    val image = when (tab) {
        AppTab.BOARDS -> Icons.Filled.GridView
        AppTab.FAVORITES -> Icons.Filled.Star
        AppTab.MEDIA -> Icons.Filled.PhotoLibrary
        AppTab.BOOKMARKS -> Icons.Filled.MenuBook
        AppTab.HISTORY -> Icons.Filled.History
        AppTab.SETTINGS -> Icons.Filled.Tune
    }
    Icon(imageVector = image, contentDescription = null, modifier = modifier)
}

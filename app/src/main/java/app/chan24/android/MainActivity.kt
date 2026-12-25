package app.chan24.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import app.chan24.android.data.BoardsRemoteDataSource
import app.chan24.android.data.DefaultBoardRepository
import app.chan24.android.data.HttpClient
import app.chan24.android.presentation.BoardCatalogScreen
import app.chan24.android.presentation.BoardCatalogViewModel
import app.chan24.android.presentation.BoardCatalogViewModelFactory

class MainActivity : ComponentActivity() {
    private val viewModel: BoardCatalogViewModel by lazy {
        ViewModelProvider(
            this,
            BoardCatalogViewModelFactory(
                DefaultBoardRepository(BoardsRemoteDataSource(HttpClient()))
            )
        )[BoardCatalogViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                BoardCatalogScreen(viewModel = viewModel)
            }
        }
    }
}

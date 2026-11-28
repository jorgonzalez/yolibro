package com.yolibro.app.ui.library

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yolibro.app.ui.components.EmptyState

/** The book collection. Empty for now: importing books comes with the library stage. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onOpenOptions: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("yolibro") },
                actions = {
                    IconButton(onClick = onOpenOptions) {
                        Icon(Icons.Default.Settings, contentDescription = "Options")
                    }
                },
            )
        },
    ) { padding ->
        EmptyState("No books yet", Modifier.padding(padding))
    }
}

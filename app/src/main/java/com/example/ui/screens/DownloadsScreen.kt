package com.example.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.viewmodel.DownloadViewModel

@Composable
fun DownloadsScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    DownloadManagerScreen(
        viewModel = viewModel,
        modifier = modifier
    )
}

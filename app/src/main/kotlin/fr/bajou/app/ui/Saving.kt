package fr.bajou.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A choice already shown to the person is saved even if they leave the screen at once. */
internal fun ViewModel.saveForSure(action: suspend () -> Unit) {
    viewModelScope.launch { withContext(NonCancellable) { action() } }
}

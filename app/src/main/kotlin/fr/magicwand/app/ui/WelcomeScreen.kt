package fr.magicwand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.magicwand.app.R

@Composable
fun WelcomeScreen(refused: Boolean, onAllow: () -> Unit, onSettings: () -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center,
) {
    Text(stringResource(R.string.welcome_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(32.dp))
    Button(onAllow, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.welcome_allow)) }
    if (refused) {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.welcome_refused), style = MaterialTheme.typography.bodyMedium)
        TextButton(onSettings, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.welcome_settings)) }
    }
}

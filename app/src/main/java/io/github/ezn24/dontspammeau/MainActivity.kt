package io.github.ezn24.dontspammeau

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ezn24.dontspammeau.data.CallRepository
import io.github.ezn24.dontspammeau.theme.DontSpamMeTheme
import io.github.ezn24.dontspammeau.ui.MainViewModel

class MainActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    // Request permissions on startup
    requestAppPermissions()

    setContent {
      val repository = CallRepository(applicationContext)
      val mainViewModel: MainViewModel = viewModel {
        MainViewModel(repository, applicationContext)
      }
      
      val themeMode by mainViewModel.themeMode.collectAsState()
      val pureBlackEnabled by mainViewModel.pureBlackEnabled.collectAsState()
      val useDynamicColor by mainViewModel.useDynamicColor.collectAsState()

      DontSpamMeTheme(
          themeMode = themeMode,
          pureBlackEnabled = pureBlackEnabled,
          dynamicColor = useDynamicColor
      ) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background
        ) {
          MainNavigation(viewModel = mainViewModel)
        }
      }
    }
  }

  private fun requestAppPermissions() {
    val permissionsToRequest = mutableListOf<String>()
    
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
      != PackageManager.PERMISSION_GRANTED) {
      permissionsToRequest.add(Manifest.permission.READ_CONTACTS)
    }

    if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
      != PackageManager.PERMISSION_GRANTED) {
      permissionsToRequest.add(Manifest.permission.READ_PHONE_STATE)
    }

    if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
      != PackageManager.PERMISSION_GRANTED) {
      permissionsToRequest.add(Manifest.permission.READ_CALL_LOG)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED) {
        permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
      }
    }

    if (permissionsToRequest.isNotEmpty()) {
      ActivityCompat.requestPermissions(this, permissionsToRequest.toTypedArray(), 101)
    }
  }
}


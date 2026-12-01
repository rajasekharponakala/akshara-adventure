package io.github.rajasekharponakala.akshara

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.rajasekharponakala.akshara.ui.AksharaApp
import io.github.rajasekharponakala.akshara.ui.AksharaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AksharaTheme {
                AksharaApp()
            }
        }
    }
}

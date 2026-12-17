package com.github.shirorikka.freetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.shirorikka.freetv.ui.navigation.FreeTvNavHost
import com.github.shirorikka.freetv.ui.theme.FreeTVTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FreeTVTheme {
                FreeTvNavHost()
            }
        }
    }
}
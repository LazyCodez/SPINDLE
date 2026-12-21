package com.lazycodez.spindle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.signInWith
import io.github.jan.supabase.auth.signUpWith
import kotlinx.coroutines.launch

private val Background = Color(0xFF090B10)
private val Panel = Color(0xFF141A23)
private val Accent = Color(0xFFB8F36B)

private val supabase = createSupabaseClient(
    supabaseUrl = BuildConfig.SUPABASE_URL,
    supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    install(Auth)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SpindleApp() }
    }
}

@Composable
private fun SpindleApp() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var isSignedIn by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Sign in to access your SPINDLE account.") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            isSignedIn = supabase.auth.currentSessionOrNull() != null
        } catch (_: Exception) {
            isSignedIn = false
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = Panel,
            primary = Accent,
            onPrimary = Color(0xFF10150B)
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Accent, shape = RoundedCornerShape(11.dp)) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = Color(0xFF10150B),
                            modifier = Modifier.padding(9.dp).size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("SPINDLE", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(24.dp))

                if (isSignedIn) {
                    Text(
                        "Your sound,\nyour rules.",
                        fontSize = 38.sp,
                        lineHeight = 42.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "You're signed in. Your cloud music library is the next part to connect.",
                        color = Color(0xFF9AA5B4)
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                try {
                                    supabase.auth.signOut()
                                    isSignedIn = false
                                    password = ""
                                    message = "You've been signed out."
                                } catch (e: Exception) {
                                    message = e.message ?: "Couldn't sign out. Please try again."
                                } finally {
                                    isLoading = false
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isLoading) "Please wait…" else "Sign out")
                    }
                } else {
                    Text(
                        if (isSignUp) "Create your\nSPINDLE account." else "Your sound,\nyour rules.",
                        fontSize = 36.sp,
                        lineHeight = 41.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (isSignUp) "Create an account to use the same library across your devices."
                        else "Sign in with the same account you use on the SPINDLE website.",
                        color = Color(0xFF9AA5B4)
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )

                    Button(
                        onClick = {
                            if (email.isBlank() || password.isBlank()) {
                                message = "Enter your email and password first."
                            } else {
                                scope.launch {
                                    isLoading = true
                                    message = if (isSignUp) "Creating your account…" else "Signing in…"
                                    try {
                                        if (isSignUp) {
                                            supabase.auth.signUpWith(Email) {
                                                this.email = email.trim()
                                                this.password = password
                                            }
                                            isSignedIn = supabase.auth.currentSessionOrNull() != null
                                            message = if (isSignedIn) {
                                                "Account created. You're signed in."
                                            } else {
                                                "Account created. Check your email for a confirmation link, then sign in."
                                            }
                                        } else {
                                            supabase.auth.signInWith(Email) {
                                                this.email = email.trim()
                                                this.password = password
                                            }
                                            isSignedIn = supabase.auth.currentSessionOrNull() != null
                                            message = if (isSignedIn) "Signed in successfully."
                                            else "Sign-in finished, but no active session was returned."
                                        }
                                    } catch (e: Exception) {
                                        message = e.message ?: "Something went wrong. Please try again."
                                    } finally {
                                        isLoading = false
                                    }
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when {
                                isLoading -> "Please wait…"
                                isSignUp -> "Create account"
                                else -> "Sign in"
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            isSignUp = !isSignUp
                            message = if (isSignUp) "Sign in to your existing account."
                            else "Create a new SPINDLE account."
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(if (isSignUp) "Already have an account? Sign in" else "New to SPINDLE? Create an account")
                    }
                }

                Text(message, color = Color(0xFF9AA5B4), fontSize = 12.sp)
                Spacer(Modifier.weight(1f))

                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, null, tint = Accent, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (isSignedIn) "Ready for your library" else "Your music, in one place", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (isSignedIn) "Cloud library connection is next"
                                else "Private music collection across your devices",
                                color = Color(0xFF9AA5B4),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

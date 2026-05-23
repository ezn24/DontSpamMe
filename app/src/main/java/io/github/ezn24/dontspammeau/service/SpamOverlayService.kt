package io.github.ezn24.dontspammeau.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.animation.core.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.ezn24.dontspammeau.data.CallRepository
import io.github.ezn24.dontspammeau.ui.EnglishStrings
import io.github.ezn24.dontspammeau.ui.TraditionalChineseStrings
import io.github.ezn24.dontspammeau.ui.AppStrings
import io.github.ezn24.dontspammeau.ui.localizeReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.telephony.TelephonyManager

class SpamOverlayService : Service() {

    companion object {
        const val ACTION_SHOW_POPUP = "io.github.ezn24.dontspammeau.action.SHOW_POPUP"
        const val ACTION_SHOW_TEST_POPUP = "io.github.ezn24.dontspammeau.action.SHOW_TEST_POPUP"
        const val ACTION_DISMISS_POPUP = "io.github.ezn24.dontspammeau.action.DISMISS_POPUP"

        const val EXTRA_NUMBER = "extra_number"
        const val EXTRA_CARRIER = "extra_carrier"
        const val EXTRA_SCORE = "extra_score"
        const val EXTRA_REASON = "extra_reason"
    }

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private lateinit var repository: CallRepository
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var dismissJob: Job? = null
    private var phoneStateReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        repository = CallRepository(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        lifecycleOwner = ServiceLifecycleOwner().apply {
            performRestore(null)
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY

        when (intent.action) {
            ACTION_SHOW_POPUP, ACTION_SHOW_TEST_POPUP -> {
                val number = intent.getStringExtra(EXTRA_NUMBER) ?: ""
                val carrier = intent.getStringExtra(EXTRA_CARRIER) ?: "Unknown"
                val score = intent.getIntExtra(EXTRA_SCORE, 0)
                val reason = intent.getStringExtra(EXTRA_REASON) ?: "Potential Spam"
                val isTest = intent.action == ACTION_SHOW_TEST_POPUP

                showOverlay(number, carrier, score, reason, isTest)
                startAutoDismissTimer()
            }
            ACTION_DISMISS_POPUP -> {
                dismissOverlay()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startAutoDismissTimer() {
        dismissJob?.cancel()
        dismissJob = CoroutineScope(Dispatchers.Main).launch {
            // Auto dismiss after 15 seconds
            delay(15000)
            dismissOverlay()
            stopSelf()
        }
    }

    private fun showOverlay(number: String, carrier: String, score: Int, reason: String, isTest: Boolean) {
        dismissOverlay() // Remove any existing view first

        if (!isTest && phoneStateReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
                        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                        if (state == TelephonyManager.EXTRA_STATE_IDLE || state == TelephonyManager.EXTRA_STATE_OFFHOOK) {
                            dismissOverlay()
                            stopSelf()
                        }
                    }
                }
            }
            phoneStateReceiver = receiver
            val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            registerReceiver(receiver, filter)
        }

        val localLifecycleOwner = lifecycleOwner ?: return
        val context = applicationContext
        val initialY = repository.getSetting("popup_y_position", 300)
        
        val language = repository.getSetting("app_language", "en")
        val strings = if (language == "zh-TW") TraditionalChineseStrings else EnglishStrings

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            x = 0
            y = initialY
        }

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(localLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(localLifecycleOwner)
            setViewTreeViewModelStoreOwner(localLifecycleOwner)
            
            setContent {
                var currentY by remember { mutableStateOf(initialY) }
                
                val infiniteTransition = rememberInfiniteTransition(label = "pulsate")
                val scale by infiniteTransition.animateFloat(
                    initialValue = 0.9f,
                    targetValue = 1.15f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1000, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "scale"
                )
                val alpha by infiniteTransition.animateFloat(
                    initialValue = 0.6f,
                    targetValue = 1.0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1000, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "alpha"
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(12.dp, shape = RoundedCornerShape(16.dp))
                            .background(
                                color = Color(0xF2161618),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color(0xFFEF5350),
                                        Color(0xFFFFB74D)
                                    )
                                ),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { _ ->
                                        dismissJob?.cancel()
                                    },
                                    onDragEnd = {
                                        repository.setSetting("popup_y_position", params.y)
                                        startAutoDismissTimer()
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        currentY += dragAmount.y.toInt()
                                        params.y = currentY.coerceIn(20, 2000)
                                        try {
                                            windowManager?.updateViewLayout(this@apply, params)
                                        } catch (e: Exception) {
                                            android.util.Log.e("SpamOverlayService", "Failed to update layout: ${e.message}")
                                        }
                                    }
                                )
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = Color(0x4DFFFFFF),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isTest) strings.testOverlayTitle else strings.spamWarningDetected,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isTest) Color(0xFF64B5F6) else Color(0xFFEF5350),
                                        letterSpacing = 1.sp
                                    )
                                }
                                
                                IconButton(
                                    onClick = {
                                        dismissOverlay()
                                        stopSelf()
                                    },
                                    modifier = Modifier
                                        .size(22.dp)
                                        .background(Color(0x1AFFFFFF), shape = RoundedCornerShape(11.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = strings.close,
                                        tint = Color(0xCCFFFFFF),
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (isTest) Color(0xFF64B5F6) else Color(0xFFEF5350),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer(
                                            scaleX = scale,
                                            scaleY = scale,
                                            alpha = alpha
                                        )
                                )
                                Text(
                                    text = number,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    modifier = Modifier
                                        .background(Color(0x15FFFFFF), shape = RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    val displayCarrier = if (carrier.isBlank() || carrier.equals("Unknown", ignoreCase = true)) strings.unknownLabel else carrier
                                    Text(
                                        text = displayCarrier,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xB3FFFFFF),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val scoreBg = if (score >= 80) Color(0x26EF5350) else Color(0x26FFB74D)
                                val scoreText = if (score >= 80) Color(0xFFEF5350) else Color(0xFFFFB74D)
                                Box(
                                    modifier = Modifier
                                        .background(scoreBg, shape = RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = String.format(strings.spamScorePercent, score),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = scoreText
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0x08FFFFFF), shape = RoundedCornerShape(6.dp))
                                    .padding(vertical = 2.dp, horizontal = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(16.dp)
                                            .width(2.5.dp)
                                            .background(
                                                color = if (isTest) Color(0xFF64B5F6) else Color(0xFFEF5350),
                                                shape = RoundedCornerShape(1.5.dp)
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = strings.localizeReason(reason),
                                        fontSize = 11.sp,
                                        color = Color(0xD9FFFFFF),
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(6.dp))
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isTest) Arrangement.End else Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isTest) {
                                    Text(
                                        text = strings.dragToAdjust,
                                        fontSize = 9.sp,
                                        color = Color(0x66FFFFFF),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            dismissOverlay()
                                            stopSelf()
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0x1AFFFFFF),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(strings.dismiss, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            CoroutineScope(Dispatchers.IO).launch {
                                                repository.blockRuleDao.insertRule(
                                                    io.github.ezn24.dontspammeau.data.BlockRule(
                                                        pattern = number,
                                                        isBlacklist = true,
                                                        label = strings.labelBlockedFromPopup
                                                    )
                                                )
                                            }
                                            dismissOverlay()
                                            stopSelf()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color.Transparent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .height(28.dp)
                                            .weight(1f)
                                            .background(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(Color(0xFFE53935), Color(0xFFD32F2F))
                                                ),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                    ) {
                                        Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(10.dp), tint = Color.White)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = strings.blockAndReport,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    
                                    Button(
                                        onClick = {
                                            dismissOverlay()
                                            stopSelf()
                                        },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(28.dp)
                                            .weight(1f),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0x1AFFFFFF),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = strings.dismiss,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        try {
            windowManager?.addView(view, params)
            composeView = view
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun dismissOverlay() {
        dismissJob?.cancel()
        phoneStateReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                // Ignore
            }
            phoneStateReceiver = null
        }
        composeView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            composeView = null
        }
    }

    override fun onDestroy() {
        dismissOverlay()
        lifecycleOwner?.let {
            it.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            it.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        super.onDestroy()
    }

    // Custom LifecycleOwner helper for hosting ComposeView inside Service
    private class ServiceLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        override val lifecycle: Lifecycle = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry = savedStateRegistryController.savedStateRegistry
        override val viewModelStore: ViewModelStore = store

        fun handleLifecycleEvent(event: Lifecycle.Event) {
            lifecycleRegistry.handleLifecycleEvent(event)
        }

        fun performRestore(savedState: Bundle?) {
            savedStateRegistryController.performRestore(savedState)
        }
    }
}

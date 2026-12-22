package com.retroplay.feature.game.touch

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.tv.material3.Icon
import com.retroplay.R
import com.retroplay.domain.input.*
import kotlin.math.abs

// Vetor de rotação do Android combina acelerômetro e giroscópio sem usar o norte magnético.
private val wheelSensors = listOf(Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER)
fun wheelAvailable(sm: SensorManager?) = wheelSensors.any { sm?.getDefaultSensor(it) != null }

@Composable
private fun movement(types: List<Int>, key: Any, stopped: () -> Unit, sample: (SensorEvent, Int) -> Unit) {
    val ctx = LocalContext.current
    val deliver by rememberUpdatedState(sample)
    LifecycleResumeEffect(key) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        @Suppress("DEPRECATION")
        val display = (ctx.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) = deliver(e, display.rotation)
        }
        if (sm != null) for (type in types) {
            val sensor = sm.getDefaultSensor(type) ?: continue
            if (sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)) break
        }
        onPauseOrDispose { sm?.unregisterListener(listener); stopped() }
    }
}

@Composable
internal fun rememberGyroAim(sensitivity: GyroSensitivity, zone: MotionZone, continuous: Boolean): State<Pair<Float,Float>> {
    val aim = remember { mutableStateOf(0f to 0f) }
    if (continuous) {
        val matrix = remember { FloatArray(9) }
        val controls = remember(zone,sensitivity) { HeldAim(zone,sensitivity) }
        movement(listOf(Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GYROSCOPE),
            controls, { controls.reset(); aim.value = 0f to 0f }) { e,r ->
            aim.value = if (e.sensor.type == Sensor.TYPE_GYROSCOPE)
                controls.rate(e.timestamp,e.values[0],e.values[1],r)
            else {
                SensorManager.getRotationMatrixFromVector(matrix,e.values)
                controls.orientation(matrix,r)
            }
        }
        return aim
    }
    val filter = remember(sensitivity,zone) { arrayOfNulls<MotionAim>(4) }
    movement(listOf(Sensor.TYPE_GYROSCOPE), filter, { filter.fill(null); aim.value = 0f to 0f }) { e,r ->
        val f = filter[r] ?: MotionAim(zone,sensitivity).also { filter.fill(null); filter[r] = it }
        val (x,y) = f.update(e.timestamp,e.values[0],e.values[1],r)
        aim.value = (kotlin.math.round(x*50)/50f) to (kotlin.math.round(y*50)/50f)
    }
    return aim
}

@Composable
internal fun rememberTiltSteer(touches: List<Touch>, model: VirtualPadModel, sensitivity: SteerSensitivity, zone: MotionZone): State<Float> {
    val steer = remember { mutableStateOf(0f) }
    val filter = remember(zone,sensitivity) { WheelMotion(zone,sensitivity) }
    val rotation = remember { intArrayOf(-1) }
    val matrix = remember { FloatArray(9) }
    val pressed = touches.any { model.dpad.hit(it.startX,it.startY,model.dpad.width * 0.18f) }
    LaunchedEffect(pressed) { if (pressed) { filter.reset(); steer.value = 0f } }
    movement(wheelSensors, filter, { filter.reset(); steer.value = 0f }) { e,r ->
        if (r != rotation[0]) { rotation[0] = r; filter.reset() }
        val x = if (e.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(matrix,e.values)
            WheelMotion.screenX(matrix[6],matrix[7],r) * SensorManager.GRAVITY_EARTH
        } else WheelMotion.screenX(e.values[0],e.values[1],r)
        steer.value = filter.update(e.timestamp,x)
    }
    return steer
}

/** Reserva um alvo livre ao lado do menu. Em layouts lotados há também o atalho na pausa. */
@Composable
internal fun MotionShortcut(model: VirtualPadModel, width: Float, height: Float, on: Boolean, race: Boolean, accent: Color, toggle: () -> Unit) {
    val position = remember(model,width,height) {
        val menu = model.elements.firstOrNull { it.id == "menu" } ?: return@remember null
        val y = menu.y.coerceAtLeast(26f)
        listOf(1,-1,2,-2).map { menu.x + it * (menu.width/2 + 32f) }.firstOrNull { x ->
            x in 26f..(width-26f) && y+24 <= height && model.elements.none {
                abs(it.x-x) < it.width/2+25f && abs(it.y-y) < it.height/2+25f
            }
        }?.let { it to y } ?: (26..(height.toInt()-26) step 12).firstNotNullOfOrNull { row ->
            (26..(width.toInt()-26) step 12).firstOrNull { col ->
                model.elements.none { abs(it.x-col) < it.width/2+25 && abs(it.y-row) < it.height/2+25 }
            }?.let { it.toFloat() to row.toFloat() }
        }
    } ?: return
    Box(Modifier.offset((position.first-24).dp,(position.second-24).dp).size(48.dp).clip(CircleShape)
        .testTag("motion_shortcut").toggleable(on,role=Role.Switch) { toggle() },contentAlignment=Alignment.Center) {
        Box(Modifier.size(34.dp).background(if (on) accent else Color.Black.copy(alpha=.57f),CircleShape),contentAlignment=Alignment.Center) {
            Icon(painterResource(if (race) R.drawable.ic_motion_wheel else R.drawable.ic_gm_aim),
                stringResource(R.string.motion_toggle),
                Modifier.size(21.dp), tint=if (on) Color.Black else Color.White)
        }
    }
}

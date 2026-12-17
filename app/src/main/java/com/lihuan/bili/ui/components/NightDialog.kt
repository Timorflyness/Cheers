package com.lihuan.bili.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.ui.theme.AppText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 午夜提醒弹窗。
 *
 * 到点必须二选一：点「继续观看」才放行，点「关机睡觉」直接把软件退掉；
 * 返回键、点外面都不关，要关只能选边站。
 */
@Composable
fun NightDialog(onContinue: () -> Unit, onSleep: () -> Unit) {
    val cardTop = Color(0xFF232B4D)
    val cardBottom = Color(0xFF0C1122)
    val moonCut = Color(0xFF1A2142)
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    Dialog(
        onDismissRequest = { /* 必须选一个才关 */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 42.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
                    .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(28.dp))
                    .padding(horizontal = 24.dp)
                    .padding(top = 28.dp, bottom = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 月亮：一圈柔光 + 一弯月牙 + 几点星
                Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(96.dp)) {
                        val r = size.minDimension / 2f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0x55FFE9A8), Color(0x00FFE9A8)),
                                center = center,
                                radius = r,
                            ),
                            radius = r,
                            center = center,
                        )
                        // 满月，再用背景色挖掉一块，剩下的就是月牙
                        drawCircle(Color(0xFFFFF2C6), radius = r * 0.46f, center = center)
                        drawCircle(
                            color = moonCut,
                            radius = r * 0.46f,
                            center = Offset(center.x + r * 0.30f, center.y - r * 0.16f),
                        )
                        // 月牙尖上那一点亮，像反光
                        drawCircle(
                            color = Color(0x66FFFFFF),
                            radius = r * 0.04f,
                            center = Offset(center.x - r * 0.26f, center.y + r * 0.10f),
                        )
                        // 星星
                        val stars = listOf(
                            Offset(center.x + r * 0.62f, center.y - r * 0.52f) to r * 0.030f,
                            Offset(center.x + r * 0.78f, center.y + r * 0.08f) to r * 0.022f,
                            Offset(center.x - r * 0.66f, center.y - r * 0.40f) to r * 0.020f,
                        )
                        stars.forEach { (p, radius) ->
                            drawCircle(Color(0x99FFE9A8), radius = radius, center = p)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                BasicText(
                    "夜深了",
                    style = AppText.title(23f).copy(
                        color = Color(0xFFF4F1FF),
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                        letterSpacing = 3.sp,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "明天再看也行",
                    style = AppText.normal(13f).copy(color = Color(0xB3FFFFFF), letterSpacing = 1.sp),
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    "现在 $clock · 说好今晚要早睡的",
                    style = AppText.numbers(10.5f).copy(color = Color(0x66FFFFFF)),
                )

                Spacer(Modifier.height(24.dp))
                // 主选项：留下来接着看
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFFFF8FC0), Color(0xFFB07BFF)),
                            )
                        )
                        .clickable { onContinue() },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "继续观看",
                        style = AppText.normal(14f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                // 次选项：这次就睡
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                        .clickable { onSleep() },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "关机睡觉",
                        style = AppText.normal(13.5f).copy(color = Color(0xCCFFFFFF)),
                    )
                }
                Spacer(Modifier.height(12.dp))
                BasicText(
                    "选一个才能继续",
                    style = AppText.normal(9.5f).copy(
                        color = Color(0x59FFFFFF),
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}

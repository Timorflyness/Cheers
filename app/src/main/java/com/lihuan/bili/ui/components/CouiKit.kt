package com.lihuan.bili.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Group
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text

/**
 * 全 App 统一的 COUI 确认弹窗：标题 + 说明 + 取消/确定。
 * 以前各页自己画的圆角 Dialog 全部收敛到这里，样式只改一处就全生效。
 */
@Composable
fun CouiConfirmDialog(
    title: String,
    message: String = "",
    confirmText: String = "确定",
    dismissText: String = "取消",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        confirmAction = CouiDialogAction(text = confirmText, onClick = {
            onConfirm()
            onDismiss()
        }),
        title = title,
        message = message,
        dismissAction = CouiDialogAction(text = dismissText, onClick = onDismiss),
    )
}

/**
 * COUI 列表卡片：直接复用官方 Group 的圆角、卡片底色和 16dp 外边距。
 * 关注/粉丝、观看历史、稍后再看、收藏夹这些数据行统一用它包一层。
 */
@Composable
fun CouiListCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Group(modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
    }
}

/** COUI 输入弹窗：用于新建收藏夹、屏蔽词这类单段文本。 */
@Composable
fun CouiInputDialog(
    title: String,
    initial: String = "",
    placeholder: String = "",
    confirmText: String = "保存",
    singleLine: Boolean = true,
    maxLength: Int = 500,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    Dialog(
        onDismissRequest = onDismiss,
        confirmAction = CouiDialogAction(text = confirmText, onClick = { onConfirm(value) }),
        title = title,
        dismissAction = CouiDialogAction(text = "取消", onClick = onDismiss),
        content = {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (singleLine) 44.dp else 180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .padding(top = 6.dp),
            ) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        kind = CouiTextKind.ItemSummary,
                        modifier = Modifier.padding(top = 11.dp, start = 12.dp),
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { if (it.length <= maxLength) value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    singleLine = singleLine,
                    textStyle = AppText.normal(13.5f).copy(color = AppColors.primary),
                    cursorBrush = SolidColor(AppColors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
                    keyboardActions = KeyboardActions(onDone = { onConfirm(value) }),
                )
            }
        },
    )
}

/**
 * 不画任何按压反馈的 Indication。
 * 三指下滑截图时三根手指是压在列表上的，默认水波纹/按压底色会把那几行整块压深，
 * 看起来像"这几块被按住了"。列表类页面套一层它，手指停在上面也不会变色。
 */
object NoIndication : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource):
        androidx.compose.ui.node.DelegatableNode = object : androidx.compose.ui.Modifier.Node() {}

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0x4E4F494E
}

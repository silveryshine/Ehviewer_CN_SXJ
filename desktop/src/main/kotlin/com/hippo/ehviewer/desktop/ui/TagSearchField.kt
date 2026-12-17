package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * 带标签翻译补全的输入框：中文/英文子串匹配，选中后填入英文标签。
 *
 * 补全层刻意不使用可获焦的 DropdownMenu：
 * 1. 不抢输入框焦点；
 * 2. 固定从输入框下方展开并限制高度，避免盖住输入框。
 */
@Composable
fun TagSearchField(
    viewModel: MainViewModel,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    var expanded by remember { mutableStateOf(false) }
    var fieldWidthPx by remember { mutableStateOf(0) }
    val ready = viewModel.tagDatabaseReady
    val version = viewModel.tagDatabaseVersion
    val suggestions = remember(value, ready, version) {
        if (value.isBlank() || !ready) emptyList() else viewModel.tagSuggestions(value)
    }
    val density = LocalDensity.current
    Box(
        modifier.onGloballyPositioned { fieldWidthPx = it.size.width },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                onValueChange(it)
                expanded = true
            },
            singleLine = true,
            label = { Text(label) },
            shape = shape,
            modifier = Modifier.fillMaxWidth(),
        )
        if (expanded && suggestions.isNotEmpty()) {
            Popup(
                popupPositionProvider = BelowAnchorPositionProvider,
                properties = PopupProperties(focusable = false),
                onDismissRequest = { expanded = false },
            ) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .width(with(density) { fieldWidthPx.toDp() })
                        .heightIn(max = 320.dp),
                ) {
                    LazyColumn {
                        items(suggestions) { suggestion ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onValueChange(suggestion.second)
                                        expanded = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    suggestion.first,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    suggestion.second,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private object BelowAnchorPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gap = 4
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height - gap) {
            below
        } else {
            (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(gap)
        }
        return IntOffset(x, y)
    }
}

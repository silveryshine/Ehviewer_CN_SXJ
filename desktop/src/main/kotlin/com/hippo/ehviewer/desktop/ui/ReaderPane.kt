package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ReaderPane(viewModel: MainViewModel) {
    val state = viewModel.readerState ?: return
    val focusRequester = remember { FocusRequester() }
    var lastWheelAt by remember { mutableStateOf(0L) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || state.pages.isEmpty()) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionLeft, Key.A -> {
                        viewModel.readerPrev()
                        true
                    }

                    Key.DirectionRight, Key.D, Key.Spacebar -> {
                        viewModel.readerNext()
                        true
                    }

                    Key.MoveHome -> {
                        viewModel.readerGoTo(0)
                        true
                    }

                    Key.MoveEnd -> {
                        viewModel.readerGoTo(state.pages.lastIndex)
                        true
                    }

                    Key.Escape -> {
                        viewModel.closeReader()
                        true
                    }

                    else -> false
                }
            },
    ) {
        val image = state.bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(top = 52.dp, bottom = 84.dp),
                contentScale = ContentScale.Fit,
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (delta == 0f) {
                        return@onPointerEvent
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastWheelAt < 250) {
                        return@onPointerEvent
                    }
                    lastWheelAt = now
                    if (delta > 0) viewModel.readerNext() else viewModel.readerPrev()
                    focusRequester.requestFocus()
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (state.pages.isNotEmpty()) {
                            if (offset.x < size.width / 2f) {
                                viewModel.readerPrev()
                            } else {
                                viewModel.readerNext()
                            }
                            focusRequester.requestFocus()
                        }
                    }
                },
        )

        if (state.loading) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        state.error?.let { error ->
            Text(
                error,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = viewModel::closeReader) { Text("返回") }
            Spacer(Modifier.width(12.dp))
            Text(
                state.info.title ?: "(untitled)",
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${state.index + 1} / ${state.pages.size}",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val maxIndex = (state.pages.size - 1).coerceAtLeast(1)
            var sliderValue by remember(state.index) { mutableStateOf(state.index.toFloat()) }
            Slider(
                value = sliderValue.coerceIn(0f, maxIndex.toFloat()),
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { viewModel.readerGoTo(sliderValue.toInt()) },
                valueRange = 0f..maxIndex.toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = viewModel::readerPrev,
                    enabled = state.pages.isNotEmpty() && state.index > 0,
                ) { Text("上一页") }
                Spacer(Modifier.width(16.dp))
                Text(
                    "${state.index + 1} / ${state.pages.size}",
                    color = Color.White,
                )
                Spacer(Modifier.width(16.dp))
                Button(
                    onClick = viewModel::readerNext,
                    enabled = state.pages.isNotEmpty() && state.index < state.pages.lastIndex,
                ) { Text("下一页") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "←/A 上一页 · →/D/空格 下一页 · Home/End 首尾 · Esc 返回 · 点击左右/滚轮翻页",
                color = Color(0xFFBBBBBB),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

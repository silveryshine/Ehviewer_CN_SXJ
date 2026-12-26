package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.Image
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import com.hippo.ehviewer.desktop.LocalWindowState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ReaderPane(viewModel: MainViewModel) {
    val state = viewModel.readerState ?: return
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.index)
    val scrollbarAdapter = rememberScrollbarAdapter(listState)
    val windowState = LocalWindowState.current
    var lastWheelAt by remember { mutableStateOf(0L) }
    var fullscreen by remember { mutableStateOf(false) }
    var zoom by remember(state.index, state.fitMode) { mutableStateOf(1f) }
    var pan by remember(state.index, state.fitMode) { mutableStateOf(Offset.Zero) }
    var jumpText by remember { mutableStateOf("") }

    fun setFullscreen(value: Boolean) {
        fullscreen = value
        windowState?.placement = if (value) WindowPlacement.Fullscreen else WindowPlacement.Floating
    }

    DisposableEffect(Unit) {
        onDispose {
            windowState?.placement = WindowPlacement.Floating
        }
    }

    LaunchedEffect(Unit) {
        if (System.getenv("EHV_READER_FULLSCREEN") == "1") {
            kotlinx.coroutines.delay(800)
            setFullscreen(true)
        }
    }

    LaunchedEffect(state.mode) {
        focusRequester.requestFocus()
    }

    LaunchedEffect(state.mode, listState, state.pages.size) {
        if (state.mode == ReaderMode.CONTINUOUS && state.pages.isNotEmpty()) {
            listState.scrollToItem(state.index.coerceIn(0, state.pages.lastIndex))
            snapshotFlow { listState.firstVisibleItemIndex }.collect { index ->
                viewModel.saveReaderProgress(index)
            }
        }
    }

    fun goPrev() {
        if (state.mode == ReaderMode.CONTINUOUS) {
            scope.launch {
                listState.animateScrollToItem((listState.firstVisibleItemIndex - 1).coerceAtLeast(0))
            }
        } else {
            viewModel.readerPrev()
        }
    }

    fun goNext() {
        if (state.mode == ReaderMode.CONTINUOUS) {
            scope.launch {
                listState.animateScrollToItem(
                    (listState.firstVisibleItemIndex + 1).coerceAtMost(state.pages.lastIndex.coerceAtLeast(0))
                )
            }
        } else {
            viewModel.readerNext()
        }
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
                        goPrev()
                        true
                    }

                    Key.DirectionRight, Key.D, Key.Spacebar -> {
                        goNext()
                        true
                    }

                    Key.MoveHome -> {
                        if (state.mode == ReaderMode.CONTINUOUS) {
                            scope.launch { listState.scrollToItem(0) }
                        } else {
                            viewModel.readerGoTo(0)
                        }
                        true
                    }

                    Key.MoveEnd -> {
                        if (state.mode == ReaderMode.CONTINUOUS) {
                            scope.launch { listState.scrollToItem(state.pages.lastIndex) }
                        } else {
                            viewModel.readerGoTo(state.pages.lastIndex)
                        }
                        true
                    }

                    Key.Escape -> {
                        viewModel.closeReader()
                        true
                    }

                    Key.C -> {
                        viewModel.cycleReaderMode()
                        true
                    }

                    Key.R -> {
                        viewModel.toggleReaderDirection()
                        true
                    }

                    Key.F11, Key.F -> {
                        setFullscreen(!fullscreen)
                        true
                    }

                    Key.M -> {
                        viewModel.cycleReaderFitMode()
                        true
                    }

                    else -> false
                }
            },
    ) {
        when (state.mode) {
            ReaderMode.CONTINUOUS -> {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(top = 52.dp, bottom = 132.dp, end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(state.pages.size) { index ->
                            ContinuousPage(viewModel, index)
                        }
                    }
                    VerticalScrollbar(
                        adapter = scrollbarAdapter,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .padding(top = 52.dp, bottom = 132.dp)
                            .width(12.dp),
                    )
                }
            }

            ReaderMode.DOUBLE -> {
                DoubleReader(viewModel, state)
            }

            ReaderMode.SINGLE -> {
            val image = state.bitmap
            if (image != null) {
                val imageScale = when (state.fitMode) {
                    ReaderFitMode.FIT -> ContentScale.Fit
                    ReaderFitMode.WIDTH -> ContentScale.FillWidth
                    ReaderFitMode.HEIGHT -> ContentScale.FillHeight
                    ReaderFitMode.ORIGINAL -> ContentScale.None
                }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 52.dp, bottom = 132.dp)
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                            transformOrigin = TransformOrigin.Center
                        },
                    contentScale = imageScale,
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
                        if (event.keyboardModifiers.isCtrlPressed) {
                            zoom = (zoom * if (delta > 0) 1.15f else 1f / 1.15f).coerceIn(1f, 8f)
                            if (zoom <= 1f) {
                                pan = Offset.Zero
                            }
                            focusRequester.requestFocus()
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
                    .pointerInput(state.index, state.fitMode) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 8f)
                            pan += panChange
                            val maxX = size.width * (zoom - 1f) / 2f
                            val extraY = if (state.fitMode == ReaderFitMode.WIDTH ||
                                state.fitMode == ReaderFitMode.ORIGINAL
                            ) size.height * 0.5f else 0f
                            val maxY = size.height * (zoom - 1f) / 2f + extraY
                            pan = Offset(
                                pan.x.coerceIn(-maxX, maxX),
                                pan.y.coerceIn(-maxY, maxY),
                            )
                            if (zoom <= 1f) {
                                pan = Offset.Zero
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                zoom = if (zoom > 1f) 1f else 2.5f
                                pan = Offset.Zero
                                focusRequester.requestFocus()
                            },
                        ) { offset ->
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
            }
        }

        state.error?.let { error ->
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { viewModel.retryReaderPage(state.index) }) { Text("重试") }
            }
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
            Button(onClick = viewModel::cycleReaderFitMode) {
                Text(state.fitMode.label)
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { setFullscreen(!fullscreen) }) {
                Text(if (fullscreen) "退出全屏" else "全屏")
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = viewModel::cycleReaderMode) {
                Text(state.mode.label)
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = viewModel::toggleReaderDirection) {
                Text(state.direction.label)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    state.archive -> "归档"
                    state.online -> "在线"
                    else -> "本地"
                },
                color = Color(0xFFBBBBBB),
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.width(8.dp))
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
            viewModel.readerLibraryWarning?.let {
                Text(it, color = Color(0xFFFFCC80), style = MaterialTheme.typography.bodySmall)
            }
            val maxIndex = (state.pages.size - 1).coerceAtLeast(1)
            var sliderValue by remember(state.index) { mutableStateOf(state.index.toFloat()) }
            Slider(
                value = sliderValue.coerceIn(0f, maxIndex.toFloat()),
                onValueChange = { sliderValue = it },
                onValueChangeFinished = {
                    val target = sliderValue.toInt()
                    if (state.mode == ReaderMode.CONTINUOUS) {
                        scope.launch { listState.scrollToItem(target) }
                    } else {
                        viewModel.readerGoTo(target)
                    }
                },
                valueRange = 0f..maxIndex.toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = ::goPrev,
                    enabled = state.pages.isNotEmpty() && state.index > 0,
                ) { Text("上一页") }
                Spacer(Modifier.width(16.dp))
                Text(
                    "${state.index + 1} / ${state.pages.size}",
                    color = Color.White,
                )
                Spacer(Modifier.width(16.dp))
                Button(
                    onClick = ::goNext,
                    enabled = state.pages.isNotEmpty() && state.index < state.pages.lastIndex,
                ) { Text("下一页") }
                Spacer(Modifier.width(16.dp))
                OutlinedTextField(
                    value = jumpText,
                    onValueChange = { value -> jumpText = value.filter { it.isDigit() }.take(6) },
                    singleLine = true,
                    placeholder = { Text("页") },
                    modifier = Modifier.width(84.dp),
                )
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = {
                        val page = jumpText.toIntOrNull()
                        if (page != null && page in 1..state.pages.size) {
                            val target = page - 1
                            if (state.mode == ReaderMode.CONTINUOUS) {
                                scope.launch { listState.scrollToItem(target) }
                            } else {
                                viewModel.readerGoTo(target)
                            }
                            jumpText = ""
                        }
                    },
                ) { Text("跳转") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                when (state.mode) {
                    ReaderMode.CONTINUOUS ->
                        "连续 · 滚轮滚动 · ←/→ 上下页 · C 模式 · R 方向 · F11 全屏 · Esc 返回"
                    ReaderMode.DOUBLE ->
                        "双页 · ←/→ 翻页 · Ctrl+滚轮缩放 · 拖动平移 · 双击缩放 · M 适应 · R 方向 · C 模式 · F11 全屏 · Esc 返回"
                    ReaderMode.SINGLE ->
                        "单页 · ←/→ 翻页 · Ctrl+滚轮缩放 · 拖动平移 · 双击缩放 · M 适应 · C 模式 · R 方向 · F11 全屏"
                },
                color = Color(0xFFBBBBBB),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun DoubleReader(viewModel: MainViewModel, state: ReaderUiState) {
    val first = state.index
    val second = (first + 1).takeIf { it <= state.pages.lastIndex }
    LaunchedEffect(first, second, state.pages.size) {
        viewModel.ensureReaderPage(first)
        second?.let { viewModel.ensureReaderPage(it) }
    }
    var zoom by remember(state.index, state.fitMode, state.direction) { mutableStateOf(1f) }
    var pan by remember(state.index, state.fitMode, state.direction) { mutableStateOf(Offset.Zero) }
    var lastWheelAt by remember { mutableStateOf(0L) }
    val imageScale = when (state.fitMode) {
        ReaderFitMode.FIT -> ContentScale.Fit
        ReaderFitMode.WIDTH -> ContentScale.FillWidth
        ReaderFitMode.HEIGHT -> ContentScale.FillHeight
        ReaderFitMode.ORIGINAL -> ContentScale.None
    }
    val hasError = viewModel.readerPageErrors[first] != null ||
        (second != null && viewModel.readerPageErrors[second] != null)

    Box(
        Modifier
            .fillMaxSize()
            .padding(top = 52.dp, bottom = 132.dp)
            .background(Color.Black)
            .clipToBounds(),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                    transformOrigin = TransformOrigin.Center
                },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (state.direction == ReaderDirection.LTR) {
                DoubleSlot(viewModel, first, Modifier.weight(1f).fillMaxHeight(), imageScale)
                second?.let { DoubleSlot(viewModel, it, Modifier.weight(1f).fillMaxHeight(), imageScale) }
            } else {
                second?.let { DoubleSlot(viewModel, it, Modifier.weight(1f).fillMaxHeight(), imageScale) }
                DoubleSlot(viewModel, first, Modifier.weight(1f).fillMaxHeight(), imageScale)
            }
        }
        if (!hasError) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onPointerEvent(PointerEventType.Scroll) { event ->
                        val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (delta == 0f) {
                            return@onPointerEvent
                        }
                        if (event.keyboardModifiers.isCtrlPressed) {
                            zoom = (zoom * if (delta > 0) 1.15f else 1f / 1.15f).coerceIn(1f, 8f)
                            if (zoom <= 1f) {
                                pan = Offset.Zero
                            }
                            return@onPointerEvent
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastWheelAt < 250) {
                            return@onPointerEvent
                        }
                        lastWheelAt = now
                        if (delta > 0) viewModel.readerNext() else viewModel.readerPrev()
                    }
                    .pointerInput(state.index, state.fitMode, state.direction) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 8f)
                            pan += panChange
                            val maxX = size.width * (zoom - 1f) / 2f
                            val extraY = if (state.fitMode == ReaderFitMode.WIDTH ||
                                state.fitMode == ReaderFitMode.ORIGINAL
                            ) size.height * 0.5f else 0f
                            val maxY = size.height * (zoom - 1f) / 2f + extraY
                            pan = Offset(
                                pan.x.coerceIn(-maxX, maxX),
                                pan.y.coerceIn(-maxY, maxY),
                            )
                            if (zoom <= 1f) {
                                pan = Offset.Zero
                            }
                        }
                    }
                    .pointerInput(state.index, state.direction) {
                        detectTapGestures(
                            onDoubleTap = {
                                zoom = if (zoom > 1f) 1f else 2.5f
                                pan = Offset.Zero
                            },
                        ) { offset ->
                            if (state.pages.isNotEmpty()) {
                                if (offset.x < size.width / 2f) {
                                    viewModel.readerPrev()
                                } else {
                                    viewModel.readerNext()
                                }
                            }
                        }
                    },
            )
        }
    }
}

@Composable
private fun DoubleSlot(
    viewModel: MainViewModel,
    index: Int,
    modifier: Modifier,
    contentScale: ContentScale,
) {
    val image = viewModel.readerPageBitmaps[index]
    val error = viewModel.readerPageErrors[index]
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        when {
            image != null -> Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )

            error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { viewModel.retryReaderPage(index) }) { Text("重试") }
            }

            else -> CircularProgressIndicator()
        }
    }
}

@Composable
private fun ContinuousPage(viewModel: MainViewModel, index: Int) {
    LaunchedEffect(index) {
        viewModel.ensureReaderPage(index)
    }
    val image = viewModel.readerPageBitmaps[index]
    val error = viewModel.readerPageErrors[index]
    val dimension = viewModel.readerPageDimensions[index]
    when {
        image != null -> Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(image.width.toFloat() / image.height),
            contentScale = ContentScale.FillWidth,
        )

        error != null -> Box(
            Modifier.fillMaxWidth().height(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { viewModel.retryReaderPage(index) }) { Text("重试") }
            }
        }

        dimension != null -> Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(dimension.width.toFloat() / dimension.height),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }

        else -> Box(
            Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
    }
}

package dev.faceforge.app

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The screens in the bottom menu. */
enum class Tab(val label: String, @DrawableRes val icon: Int) {
    GALLERY("Gallery", R.drawable.ic_gallery),
    CREATE("Create", R.drawable.ic_create),
    ITEMS("My Items", R.drawable.ic_items),
    FAVORITES("Favorites", R.drawable.ic_heart),
}

class MenuEntry(val label: String, val onClick: () -> Unit)

private val TOP_BAR = 64.dp
private val BOTTOM_BAR = 80.dp

/** Hides the bars when the page moves down and shows them as soon as it moves up. */
private class BarsScroll(private val slop: Float) : NestedScrollConnection {
    var hidden by mutableStateOf(false)
        private set
    private var travel = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Pulling at the top moves nothing but still counts, so the bars can never get stuck out of sight.
        val moved = if (consumed.y < 0) consumed.y else consumed.y + available.y.coerceAtLeast(0f)
        if (moved == 0f) return Offset.Zero
        travel = if (moved * travel < 0) moved else travel + moved
        if (travel < -slop) hidden = true
        if (travel > slop) hidden = false
        return Offset.Zero
    }
}

/**
 * The title bar and, on the main screens, the bottom menu. Both float over the page, so sliding them away never moves
 * what is being read. [content] gets the space to keep free at its start and end.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppFrame(
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    title: @Composable () -> Unit = { Text("AmazWatch") },
    tab: Tab? = null,
    onTab: (Tab) -> Unit = {},
    /** The bars return when this changes, for a page that scrolls itself to its top. */
    page: Any? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val edges = insets.asPaddingValues()
    val top = edges.calculateTopPadding()
    val bottom = edges.calculateBottomPadding()
    val slop = with(LocalDensity.current) { 8.dp.toPx() }
    val scroll = remember(tab, page) { BarsScroll(slop) } // every screen starts with its bars showing
    val away by animateFloatAsState(if (scroll.hidden) 1f else 0f, label = "bars")
    val barColor = MaterialTheme.colorScheme.surfaceContainer

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.nestedScroll(scroll).windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))) {
            content(PaddingValues(top = top + TOP_BAR, bottom = bottom + if (tab != null) BOTTOM_BAR else 0.dp))

            TopAppBar(
                title = { Box(Modifier.offset((-8).dp)) { title() } },
                modifier = Modifier.graphicsLayer { translationY = -away * size.height },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") }
                    else Icon(painterResource(R.drawable.ic_gallery), null, Modifier.size(48.dp).padding(12.dp)) // as wide as the arrow, so the title stays put
                },
                actions = actions,
                windowInsets = insets.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor),
            )
            // Stays behind, so the clock and the system buttons never lie on top of a face.
            Box(Modifier.fillMaxWidth().height(top).background(barColor))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom).background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f)))

            if (tab != null) {
                NavigationBar(
                    Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = away * size.height },
                    containerColor = barColor,
                    windowInsets = insets.only(WindowInsetsSides.Bottom),
                ) {
                    Tab.entries.forEach {
                        NavigationBarItem(it == tab, { onTab(it) }, { Icon(painterResource(it.icon), null) }, label = { Text(it.label, style = LocalTextStyle.current.let { style -> style.copy(fontWeight = if (it == tab) FontWeight.Bold else FontWeight.Normal) }) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer, selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer))
                    }
                }
            }
        }
    }
}

/** The round button at the end of the title bar, with everything that is not a screen of its own. */
@Composable
fun ProfileMenu(entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(end = 4.dp)) {
        IconButton(onClick = { open = true }) {
            Surface(Modifier.size(32.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(painterResource(R.drawable.ic_person), "Menu", Modifier.padding(6.dp))
            }
        }
        DropdownMenu(open, { open = false }) {
            entries.forEach { entry -> DropdownMenuItem({ Text(entry.label) }, onClick = { open = false; entry.onClick() }) }
        }
    }
}

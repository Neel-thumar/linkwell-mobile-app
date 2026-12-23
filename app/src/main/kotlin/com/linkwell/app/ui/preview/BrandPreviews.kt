package com.linkwell.app.ui.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.R
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.theme.Brand
import com.linkwell.app.ui.theme.LinkWellTheme

/** In-app mark, launcher icon as a round launcher shows it (72 of 108), themed icon. The first two must look the same. */
@Preview(widthDp = 400)
@Composable
fun Marks() = LinkWellTheme(darkTheme = false) {
  Row(Modifier.background(LinkWellTheme.colors.paper).padding(16.dp), Arrangement.spacedBy(16.dp)) {
    LinkWellMark(108.dp)
    Box(Modifier.size(108.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
      Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(162.dp))
      Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(162.dp))
    }
    Box(Modifier.size(108.dp).clip(CircleShape).background(LinkWellTheme.colors.accentSoft), contentAlignment = Alignment.Center) {
      Image(painterResource(R.drawable.ic_launcher_monochrome), null, Modifier.requiredSize(162.dp), colorFilter = ColorFilter.tint(Brand.Leaf))
    }
  }
}

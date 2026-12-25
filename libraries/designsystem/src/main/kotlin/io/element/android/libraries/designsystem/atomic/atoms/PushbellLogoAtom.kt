package io.element.android.libraries.designsystem.atomic.atoms

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import io.element.android.libraries.designsystem.R
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight

@Composable
fun PushbellLogoAtom(size: ElementLogoAtomSize, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.pushbell_logo), null, modifier.size(size.outerSize))
}

@PreviewsDayNight
@Composable
internal fun PushbellLogoPreview() = ElementPreview { PushbellLogoAtom(ElementLogoAtomSize.Large) }

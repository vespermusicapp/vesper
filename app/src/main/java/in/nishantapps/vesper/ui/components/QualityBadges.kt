package `in`.nishantapps.vesper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A single pill used where a full ladder would not fit, such as a downloaded copy. */
@Composable
internal fun QualityTag(text:String,modifier:Modifier=Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(Accent.copy(alpha=.16f))
        .padding(horizontal=5.dp,vertical=1.dp)) {
        Text(text,color=Accent,fontSize=8.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}

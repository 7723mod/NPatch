package top.nkbe.npatch.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import top.nkbe.npatch.ui.util.SampleStringProvider

@Preview
@Composable
fun CenterTopBar(@PreviewParameter(SampleStringProvider::class, 1) text: String) {
    NPatchTopAppBar(
        title = text
    )
}

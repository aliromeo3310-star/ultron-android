
package com.ultron.ai

import com.atiurin.ultron.core.compose.UltronComposePage
import com.atiurin.ultron.core.compose.node.UltronComposeNode

class UltronDashboardPage : UltronComposePage<UltronDashboardPage>() {
    val titleText = UltronComposeNode { hasText("ULTRON AI Dashboard") }
    val dummyMessageButton = UltronComposeNode { hasText("Add dummy message") }
}

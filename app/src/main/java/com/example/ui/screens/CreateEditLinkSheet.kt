package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ShortLink
import com.example.data.repository.SpLinkRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateEditLinkSheet(
    editingLink: ShortLink?,
    isSaving: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCreate: (title: String, targetUrl: String, customCode: String?) -> Unit,
    onUpdate: (linkId: String, title: String, targetUrl: String, active: Boolean) -> Unit,
    initialTitle: String = "",
    initialTargetUrl: String = "",
    initialCustomCode: String = ""
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(editingLink, initialTitle) { mutableStateOf(editingLink?.title ?: initialTitle) }
    var targetUrl by remember(editingLink, initialTargetUrl) { mutableStateOf(editingLink?.targetUrl ?: initialTargetUrl) }
    var customCode by remember(editingLink, initialCustomCode) { mutableStateOf(editingLink?.shortCode ?: initialCustomCode) }
    var active by remember(editingLink) { mutableStateOf(editingLink?.active ?: true) }
    var localValidationError by remember { mutableStateOf<String?>(null) }

    val previewCode = remember(customCode, editingLink) {
        if (editingLink != null) editingLink.shortCode
        else customCode.trim().ifEmpty { "auto-generated" }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (editingLink == null) "Create In-App SP Link" else "Edit SP Link",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = "Safe link verification runs right inside SP Link (4 quick verification steps -> Get Link).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = title,
                onValueChange = {
                    if (it.length <= 80) title = it
                    localValidationError = null
                },
                label = { Text("Link Title (Optional)") },
                placeholder = { Text("e.g. Project Files Download") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_title_input")
            )

            OutlinedTextField(
                value = targetUrl,
                onValueChange = {
                    targetUrl = it
                    localValidationError = null
                },
                label = { Text("Real Destination URL") },
                placeholder = { Text("https://example.com/your-file") },
                leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_url_input")
            )

            if (editingLink == null) {
                OutlinedTextField(
                    value = customCode,
                    onValueChange = {
                        if (it.length <= 24) customCode = it
                        localValidationError = null
                    },
                    label = { Text("Custom Short Code (Optional)") },
                    placeholder = { Text("Leave blank for random e.g. sp7x9k2a") },
                    supportingText = { Text("4-24 chars: letters, numbers, '-' or '_'") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("link_code_input")
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Link Active",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Allow users to resolve & verify this link",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = active,
                        onCheckedChange = { active = it }
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "In-App Safe Link Preview",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "splink://verify/$previewCode",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "Verification: 4-step protected check -> Get Link",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            val displayError = localValidationError ?: errorMessage
            if (displayError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    val normalizedUrl = SpLinkRepository.normalizeUrl(targetUrl)
                    val resolvedTitle = title.trim().ifEmpty { SpLinkRepository.deriveDefaultTitle(normalizedUrl) }.take(80)
                    val trimmedCode = customCode.trim()

                    when {
                        !SpLinkRepository.isValidHttpUrl(normalizedUrl) ->
                            localValidationError = "Please enter a valid http:// or https:// destination URL."
                        editingLink == null && trimmedCode.isNotEmpty() && !SpLinkRepository.isValidShortCode(trimmedCode) ->
                            localValidationError = "Short code must be 4-24 letters, numbers, '-' or '_'."
                        editingLink == null ->
                            onCreate(resolvedTitle, normalizedUrl, trimmedCode.ifEmpty { null })
                        else ->
                            onUpdate(editingLink.shortCode, resolvedTitle, normalizedUrl, active)
                    }
                },
                enabled = !isSaving,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_link_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Saving...")
                } else {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (editingLink == null) "Create In-App SP Link" else "Save Changes",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

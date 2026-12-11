// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the one field for a token, a password or a key: hidden by default, with an eye to see what was typed.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// Typing 40 characters blind is how a token gets mistyped, so EVERY secret of the app goes through this field and nowhere else (tools/check_app.py fails when a screen builds its own
// hidden field). The keyboard is the one for passwords, so it neither learns nor suggests what is typed; the eye only changes how the text is drawn and is not remembered.
package es.electrohobby3d.ghamonitor

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/** [tag] names the field for the tests of the screens; the eye is [tag] followed by "-eye". [supporting] is the line under the field. */
@Composable
fun SecretField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, tag: String = "", supporting: String? = null) {
    var shown by remember { mutableStateOf(false) }      // not saveable: whether a secret is on view is never kept
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = if (supporting == null) null else ({ Text(supporting) }),
        singleLine = true,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),   // the keyboard must not learn or suggest it
        trailingIcon = {
            IconButton(onClick = { shown = !shown }, modifier = if (tag.isEmpty()) Modifier else Modifier.testTag("$tag-eye")) {
                Icon(
                    imageVector = if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(if (shown) R.string.secret_hide else R.string.secret_show),
                )
            }
        },
        modifier = if (tag.isEmpty()) modifier else modifier.testTag(tag),
    )
}

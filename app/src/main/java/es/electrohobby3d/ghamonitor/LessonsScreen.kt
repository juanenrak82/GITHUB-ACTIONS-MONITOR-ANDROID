// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the lessons of the monitor: what the failures of the CI taught, read only. Off until the person turns the tab on in the settings.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.electrohobby3d.ghamonitor.core.Lesson

@Composable
fun LessonsScreen(ui: UiState, model: MonitorViewModel) {
    val list = ui.lessons
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            ScreenTitle(stringResource(R.string.tab_lessons), stringResource(R.string.lessons_subtitle))
            ErrorLine(ui, model)
            WaitingLine(ui, ui.lessons == null)
            if (list != null && !list.enabled) Text(stringResource(R.string.lessons_off), modifier = Modifier.padding(vertical = 8.dp))
            if (list != null && list.enabled) {
                Text(stringResource(R.string.lessons_apply_now), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                if (list.applyNow.isEmpty()) Text(stringResource(R.string.empty_list), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            }
        }
        if (list != null && list.enabled) {
            items(list.applyNow) { LessonCard(it, urgent = true) }
            item { Text(stringResource(R.string.lessons_library), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
            items(list.library) { LessonCard(it, urgent = false) }
        }
        item { OutlinedButton(onClick = { model.loadLessons() }, modifier = Modifier.padding(vertical = 8.dp)) { Text(stringResource(R.string.refresh)) } }
    }
}

@Composable
private fun LessonCard(lesson: Lesson, urgent: Boolean) {
    Panel(Modifier.fillMaxWidth().padding(vertical = 4.dp), tint = MonitorColors.Warning.takeIf { urgent }) {
        Text(lesson.category, style = MaterialTheme.typography.titleMedium)
        if (lesson.failures7d > 0) Text(stringResource(R.string.lessons_seen, lesson.failures7d), style = MaterialTheme.typography.labelSmall, color = MonitorColors.Muted)
        Column {
            if (lesson.what.isNotEmpty()) Text(lesson.what, style = MaterialTheme.typography.bodyMedium)
            if (lesson.why.isNotEmpty()) Text(stringResource(R.string.lessons_why, lesson.why), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            if (lesson.todo.isNotEmpty()) Text(stringResource(R.string.lessons_do, lesson.todo), style = MaterialTheme.typography.bodyMedium)
            if (lesson.guard.isNotEmpty()) Text(stringResource(R.string.lessons_guard, lesson.guard), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
            if (lesson.repos.isNotEmpty()) Text(lesson.repos.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MonitorColors.Muted)
        }
    }
}

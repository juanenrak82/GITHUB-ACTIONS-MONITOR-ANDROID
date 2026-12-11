// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - where the update of the app stands, for the About screen and the notice of a new version.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import es.electrohobby3d.ghamonitor.core.AvailableUpdate
import es.electrohobby3d.ghamonitor.core.UpdateProblem

sealed interface UpdateState {
    /** Nothing was asked: the check is made when the person presses the button, or at start when they turned that on. */
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    /** A newer version is published; nothing is downloaded until the person presses the button. */
    data class Available(val update: AvailableUpdate) : UpdateState

    /** [percent] is null while the size is not known. */
    data class Downloading(val update: AvailableUpdate, val percent: Int?) : UpdateState

    /** The file is downloaded and checked, but Android has not yet been told this app may install packages. */
    data class NeedsPermission(val update: AvailableUpdate) : UpdateState

    /** The installer of the system is open: the person confirms there. */
    data class Installing(val update: AvailableUpdate) : UpdateState

    data class Failed(val problem: UpdateProblem) : UpdateState
}

package com.pocketcode.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Line icons ported from the `#i-*` SVG sprite in `www/index.html`
 * (24x24 view box, 1.6 stroke, round caps/joins).
 */
private fun strokeIcon(name: String, vararg ds: String, strokeWidth: Float = 1.6f): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    for (d in ds) {
        builder.addPath(
            pathData = addPathNodes(d),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

private fun fillIcon(name: String, d: String): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    builder.addPath(
        pathData = addPathNodes(d),
        fill = SolidColor(Color.Black),
    )
    return builder.build()
}

object PocketIcons {
    val Menu = strokeIcon("Menu", "M4 7h16M4 12h16M4 17h16")
    val Search = strokeIcon("Search", "M5 11a6 6 0 1 0 12 0a6 6 0 1 0 -12 0", "m20 20-4.2-4.2")
    val Play = fillIcon("Play", "M8 5.2v13.6L19 12z")
    val Stop = fillIcon("Stop", "M6 6h12v12H6z")
    val More = strokeIcon("More", "M12 5v.01M12 12v.01M12 19v.01", strokeWidth = 2.6f)
    val Folder = strokeIcon("Folder", "M3.5 6.5h6l2 2h9v9a1.5 1.5 0 0 1 -1.5 1.5H5A1.5 1.5 0 0 1 3.5 17.5z")
    val File = strokeIcon("File", "M6.5 3.5h7l4 4v13h-11z", "M13.5 3.5v4h4")
    val FilePlus = strokeIcon(
        "FilePlus",
        "M6.5 3.5h7l4 4v13h-11z",
        "M13.5 3.5v4h4M12 12v5M9.5 14.5h5",
    )
    val FolderPlus = strokeIcon(
        "FolderPlus",
        "M3.5 6.5h6l2 2h9v9a1.5 1.5 0 0 1 -1.5 1.5H5A1.5 1.5 0 0 1 3.5 17.5z",
        "M12 11v5M9.5 13.5h5",
    )
    val Box = strokeIcon("Box", "m12 3 8 4.5v9L12 21l-8-4.5v-9z", "M4 7.5 12 12l8-4.5M12 12v9")
    val Gear = strokeIcon(
        "Gear",
        "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
        "M19.4 15a1.7 1.7 0 0 0 .34 1.87l.06.06-2.83 2.83-.06-.06a1.7 1.7 0 0 0 -1.87-.34 1.7 1.7 0 0 0 -1 1.55V21h-4v-.09a1.7 1.7 0 0 0 -1-1.55 1.7 1.7 0 0 0 -1.87.34l-.06.06-2.83-2.83.06-.06A1.7 1.7 0 0 0 4.6 15a1.7 1.7 0 0 0 -1.55-1H3v-4h.09a1.7 1.7 0 0 0 1.55-1 1.7 1.7 0 0 0 -.34-1.87l-.06-.06 2.83-2.83.06.06A1.7 1.7 0 0 0 9 4.6a1.7 1.7 0 0 0 1-1.55V3h4v.09a1.7 1.7 0 0 0 1 1.55 1.7 1.7 0 0 0 1.87-.34l.06-.06 2.83 2.83-.06.06A1.7 1.7 0 0 0 19.4 9c.14.61.68 1.05 1.55 1H21v4h-.09a1.7 1.7 0 0 0 -1.51 1z",
    )
    val Keyboard = strokeIcon(
        "Keyboard",
        "M4 6.5h16a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1 -1.5 1.5H4A1.5 1.5 0 0 1 2.5 16V8A1.5 1.5 0 0 1 4 6.5z",
        "M6 10h.01M9 10h.01M12 10h.01M15 10h.01M18 10h.01M6 13h.01M9 13h.01M12 13h.01M15 13h.01M18 13h.01M8 16h8",
    )
    val Command = strokeIcon(
        "Command",
        "M9 6a3 3 0 1 0 -3 3h12a3 3 0 1 0 -3-3v12a3 3 0 1 0 3-3H6a3 3 0 1 0 3 3z",
    )
    val Close = strokeIcon("Close", "m6 6 12 12M18 6 6 18")
    val Up = strokeIcon("Up", "M12 19V5M6.5 10.5 12 5l5.5 5.5")
    val Down = strokeIcon("Down", "M12 5v14M6.5 13.5 12 19l5.5-5.5")
    val Theme = strokeIcon("Theme", "M20 14.5A8 8 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z")
    val Plus = strokeIcon("Plus", "M12 5v14M5 12h14")
    val Layout = strokeIcon(
        "Layout",
        "M5 4.5h14a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5z",
        "M3.5 9.5h17M9.5 9.5v10",
    )
    val ChevronDown = strokeIcon("ChevronDown", "M6 9l6 6 6-6")
    val ChevronUp = strokeIcon("ChevronUp", "M6 15l6-6 6 6")
    val Back = strokeIcon("Back", "M15 6l-6 6 6 6")
    val Forward = strokeIcon("Forward", "M9 6l6 6-6 6")
    val Warning = strokeIcon("Warning", "M12 2 2 22h20z", "M12 9v6m0 4h.01")
    val Check = strokeIcon("Check", "M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z")
    val FolderOpen = strokeIcon(
        "FolderOpen",
        "M3.5 6.5h6l2 2h9v9a1.5 1.5 0 0 1 -1.5 1.5H5A1.5 1.5 0 0 1 3.5 17.5z",
        "M3.5 8.5v7.5a1.5 1.5 0 0 0 1.5 1.5h14a1.5 1.5 0 0 0 1.5-1.5v-7.5",
    )
    val FileCode = strokeIcon(
        "FileCode",
        "M14 2H6a2 2 0 0 0 -2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z",
        "M14 2v6h6",
        "M10 12l-2 2 2 2",
        "M14 18l2-2-2-2",
    )
    val FileText = strokeIcon(
        "FileText",
        "M14 2H6a2 2 0 0 0 -2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z",
        "M14 2v6h6",
        "M8 12h8",
        "M8 16h5",
    )
    val Terminal = strokeIcon(
        "Terminal",
        "M4 4.5h16a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5H4A1.5 1.5 0 0 1 2.5 18V6A1.5 1.5 0 0 1 4 4.5z",
        "m7 9 3 3-3 3M12.5 15H17",
    )
    val Save = strokeIcon(
        "Save",
        "M5 4h11l3 3v13H5z",
        "M8 4v5h7V4",
        "M8 15h8v5H8z",
    )
    val Edit = strokeIcon("Edit", "M4 20h4l10.5-10.5-4-4L4 16z", "M13.5 6.5l4 4")
    val Trash = strokeIcon(
        "Trash",
        "M5 7h14M9 7V4.5h6V7M7 7l1 13h8l1-13M10 11v5.5M14 11v5.5",
    )
    val Refresh = strokeIcon("Refresh", "M20 12a8 8 0 1 1 -2.34-5.66", "M20 4v5h-5")
    val History = strokeIcon("History", "M3.5 12a8.5 8.5 0 1 0 2.5-6", "M3.5 4v5h5", "M12 7.5V12l3 2")
    val DotsVertical = strokeIcon("DotsVertical", "M12 5v.01M12 12v.01M12 19v.01", strokeWidth = 2.6f)
    val MoveUp = strokeIcon("MoveUp", "M12 19V5M6.5 10.5 12 5l5.5 5.5")
    val MoveDown = strokeIcon("MoveDown", "M12 5v14M6.5 13.5 12 19l5.5-5.5")
    val Star = strokeIcon(
        "Star",
        "m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1-5.4-2.9-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z",
    )
    val Class = strokeIcon("Class", "M4 4h16v16H4z", "M4 4h16")
    val Interface = strokeIcon("Interface", "M4 4h16v16H4z", "M12 4v16M4 12h16")
    val Enum = strokeIcon("Enum", "M4 4h16v4H4zM4 8h16v4H4zM4 12h16v4H4z")
    val Function = strokeIcon("Function", "M4 16l2.5-8.5L11 13.5l2.5-8.5L18 4.5")
    val Field = strokeIcon("Field", "M12 5v14M5 12h14", "M12 5l7 7M12 19l7-7")
    val Keyword = strokeIcon("Keyword", "M12 8l4 4m0 0l-4 4m4-4H3v2h18V4h-4m0 0l4 4m0 0l-4 4")
    val Eye = strokeIcon(
        "Eye",
        "M2.5 12s3.5-6.5 9.5-6.5S21.5 12 21.5 12s-3.5 6.5-9.5 6.5S2.5 12 2.5 12z",
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6",
    )
    val EyeOff = strokeIcon(
        "EyeOff",
        "M2.5 12s3.5-6.5 9.5-6.5S21.5 12 21.5 12s-3.5 6.5-9.5 6.5S2.5 12 2.5 12z",
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6",
        "m4 4 16 16",
    )
    val Import = strokeIcon("Import", "M12 4v11M7.5 10.5 12 15l4.5-4.5", "M4 19h16")
    val Export = strokeIcon("Export", "M12 15V4M7.5 8.5 12 4l4.5 4.5", "M4 19h16")
    val Download = strokeIcon("Download", "M12 4v11M7.5 10.5 12 15l4.5-4.5", "M4 19h16")
    val Archive = strokeIcon(
        "Archive",
        "M4 5h16v14H4z",
        "M4 9h16",
        "M10 5v2m0 2v2m0 2v2",
    )
    val Copy = strokeIcon("Copy", "M9 9h10v10H9z", "M5 15V5h10")
    val Duplicate = strokeIcon(
        "Duplicate",
        "M8 8h11v11H8z",
        "M5 16V5h11",
        "M11 13.5h5M13.5 11v5",
    )
    val Cut = strokeIcon(
        "Cut",
        "M6 4l12 14M18 4 6 18",
        "M6 16a2 2 0 1 0 0 4a2 2 0 1 0 0-4",
        "M18 16a2 2 0 1 0 0 4a2 2 0 1 0 0-4",
    )
    val Paste = strokeIcon(
        "Paste",
        "M8 5h8v3H8z",
        "M6 7H4v13h16V7h-2",
        "M8 12h8M8 16h5",
    )
    val Share = strokeIcon("Share", "M12 16V4M7.5 8.5 12 4l4.5 4.5", "M5 14v5h14v-5")
    val Maximize = strokeIcon(
        "Maximize",
        "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
    )
    val Minimize = strokeIcon(
        "Minimize",
        "M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5",
    )
    val Database = strokeIcon(
        "Database",
        "M4 6c0-1.66 3.58-3 8-3s8 1.34 8 3-3.58 3-8 3-8-1.34-8-3z",
        "M4 6v6c0 1.66 3.58 3 8 3s8-1.34 8-3V6",
        "M4 12v6c0 1.66 3.58 3 8 3s8-1.34 8-3v-6",
    )
}

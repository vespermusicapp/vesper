package vesper.core

import vesper.sdk.ui.*

/** Validation for the next declarative UI ABI. Call again after IPC decoding, never trust a pack. */
object UiValidation {
    private val idPattern = Regex("[A-Za-z0-9_.:-]{1,96}")
    private fun insets(i: UiInsets) = listOf(i.start, i.top, i.end, i.bottom).all { it in 0..96 }

    fun validEnvironment(environment: UiEnvironment): Boolean =
        environment.widthDp in 1..2048 && environment.heightDp in 1..2048 &&
            environment.fontScale in 0.5f..3f && environment.presentation.lyricSize in 20..40 &&
            environment.presentation.lyricBlurDp in 0f..4f && environment.locale.matches(Regex("[A-Za-z0-9-]{1,64}")) &&
            listOf(environment.insets.start, environment.insets.top, environment.insets.end,
                environment.insets.bottom).all { it in 0..512 }

    fun valid(document: UiDocument): Boolean {
        if (document.revision < 0 || document.overlays.size > 1 || !idPattern.matches(document.screenKey)) return false
        val ids = mutableSetOf<String>()
        var nodes = 0
        var characters = 0
        var primitives = 0
        var surfaces = 0
        var focus = 0
        var animatedIcons = 0
        var vinyls = 0
        var timedWords = 0
        var blurredText = 0
        fun node(n: UiNode, depth: Int, overlay: Boolean = false, lazy: Boolean = false): Boolean {
            if (++nodes > 600 || depth > 20 || !idPattern.matches(n.id) || !ids.add(n.id)) return false
            if (n.children.size > 100 || n.columns !in 1..6) return false
            val s = n.style
            if (s.widthDp?.let { it !in 0..2048 } == true || s.heightDp?.let { it !in 0..2048 } == true ||
                s.weight !in 0f..10f || s.paddingDp !in 0..96 || s.gapDp !in 0..96 ||
                s.cornerDp !in 0..128 || s.textSp !in 8..96 || s.motionMs !in 0..2000 ||
                s.fontAsset?.let { !UiArchive.font(it) } == true ||
                s.padding?.let { !insets(it) } == true || !insets(s.margin) ||
                s.opacity !in 0f..1f || s.scale !in .25f..3f || s.rotation !in -360f..360f ||
                s.offsetXDp !in -256..256 || s.offsetYDp !in -256..256 || s.zIndex !in -10f..10f ||
                s.borderDp !in 0..12 || s.aspectRatio?.let { it !in .1f..10f } == true ||
                s.maxLines !in 1..100 || s.lineHeightSp?.let { it !in 8..160 } == true ||
                s.fontWeight?.let { it !in 100..900 } == true || s.letterSpacingSp !in -5f..10f ||
                s.scroll && n.kind !in setOf(UiKind.COLUMN, UiKind.ROW) ||
                s.blurDp !in 0f..4f || s.blurDp != 0f && n.kind != UiKind.TEXT) return false
            if (s.blurDp > 0f && ++blurredText > 40) return false
            if (s.motion == UiMotion.FOLLOW_SELECTION && n.kind != UiKind.LAZY_COLUMN) return false
            if (s.motion == UiMotion.PLAYBACK && (n.kind !in setOf(UiKind.VINYL, UiKind.SLIDER) ||
                n.min != 0f || n.max != 1f)) return false
            if (s.motion == UiMotion.TAB_LENS && (n.kind != UiKind.ROW || n.children.size !in 2..6 ||
                s.widthDp == null || s.heightDp == null || s.scroll)) return false
            if (s.wavyTrack && n.kind != UiKind.SLIDER) return false
            if (s.shape == UiShape.SCALLOPED && n.kind !in setOf(UiKind.ARTWORK, UiKind.IMAGE, UiKind.BOX)) return false
            if (n.text?.length?.let { it > 8192 } == true || n.description?.length?.let { it > 512 } == true) return false
            characters += (n.text?.length ?: 0) + (n.description?.length ?: 0)
            if (characters > 96_000) return false
            if (!n.min.isFinite() || !n.max.isFinite() || n.min > n.max ||
                n.value?.let { !it.isFinite() || it !in n.min..n.max } == true) return false
            when (val image = n.image) {
                is UiImage.PackAsset -> if (!UiArchive.image(image.path)) return false
                is UiImage.MediaArtwork -> if (!image.token.validInput(64)) return false
                null -> Unit
            }
            if (n.timedWords.isNotEmpty()) {
                val text = n.text ?: return false
                if (n.kind != UiKind.TEXT || n.timedWords.size > 128) return false
                timedWords += n.timedWords.size
                if (timedWords > 512) return false
                var last = 0
                for (word in n.timedWords) {
                    if (word.from < last || word.from >= word.to || word.to > text.length ||
                        word.startMs < 0 || word.endMs < word.startMs ||
                        word.endMs > 24L * 60 * 60 * 1000) return false
                    last = word.to
                }
            } else if (n.wordHighlight != null || n.wordArtworkHighlight) return false
            if (n.kind == UiKind.VINYL && (++vinyls > 1 || overlay || lazy ||
                n.min != 0f || n.max != 1f || n.value == null ||
                s.widthDp?.let { it !in 96..600 } != false || s.heightDp?.let { it !in 96..600 } != false)) return false
            if (n.kind == UiKind.ICON) {
                if ((n.icon == null) == (n.iconAsset == null) ||
                    n.iconAsset?.let { !UiArchive.icon(it) } == true ||
                    n.iconAnimationMs !in 200..5000) return false
                if (n.iconAnimation != UiIconAnimation.NONE && ++animatedIcons > 24) return false
            } else if (n.icon != null || n.iconAsset != null || n.iconAnimation != UiIconAnimation.NONE ||
                n.iconTint != UiIconTint.ORIGINAL) return false
            if (n.kind != UiKind.CANVAS && n.drawing.isNotEmpty() || n.drawing.size > 64) return false
            primitives += n.drawing.size
            if (primitives > 256 || n.drawing.any { primitive ->
                listOf(primitive.x, primitive.y, primitive.endX, primitive.endY).any { it !in 0f..1f } ||
                    primitive.strokeDp !in 0f..16f ||
                    primitive.kind != UiPrimitiveKind.LINE &&
                        (primitive.endX <= primitive.x || primitive.endY <= primitive.y) ||
                    primitive.kind == UiPrimitiveKind.LINE && primitive.strokeDp <= 0f
            }) return false
            if (n.kind == UiKind.VIDEO_SURFACE && (++surfaces > 1 || overlay || lazy)) return false
            if (n.focusOnMount && (n.kind != UiKind.TEXT_FIELD || overlay || lazy || ++focus > 1)) return false
            if (n.kind == UiKind.CHECKBOX && (n.min != 0f || n.max != 1f)) return false
            if (n.kind == UiKind.SLIDER && n.min >= n.max) return false
            if (n.kind == UiKind.TEXT_FIELD && (n.text?.length ?: 0) > 4096) return false
            val container = n.kind in setOf(UiKind.COLUMN, UiKind.ROW, UiKind.BOX, UiKind.LAZY_COLUMN,
                UiKind.LAZY_ROW, UiKind.GRID, UiKind.SHEET, UiKind.DIALOG, UiKind.BUTTON)
            if (!container && n.children.isNotEmpty()) return false
            return n.children.all { node(it, depth + 1, overlay, lazy || n.kind in setOf(UiKind.LAZY_COLUMN, UiKind.LAZY_ROW, UiKind.GRID)) }
        }
        fun floating(n: UiNode?, navigation: Boolean): Boolean {
            if (n == null) return true
            val height = n.style.heightDp ?: return false
            if (height !in (if (navigation) 40..80 else 44..172) || n.kind !in setOf(UiKind.ROW, UiKind.COLUMN, UiKind.BOX)) return false
            fun safe(v: UiNode): Boolean = v.kind !in setOf(UiKind.VIDEO_SURFACE, UiKind.VINYL, UiKind.SHEET,
                UiKind.DIALOG, UiKind.TEXT_FIELD) && !v.focusOnMount && v.children.all(::safe)
            return safe(n) && node(n, 0)
        }
        return node(document.root, 0) && floating(document.floating.navigation, true) &&
            floating(document.floating.miniPlayer, false) && document.overlays.all { node(it, 0, overlay = true) }
    }

    /** Only the active document revision and explicitly registered events are deliverable. */
    fun validEvent(document: UiDocument, event: UiEvent): Boolean {
        if (!valid(document) || event.revision != document.revision || !idPattern.matches(event.nodeId)) return false
        fun find(n: UiNode): UiNode? =
            if (n.id == event.nodeId) n else n.children.firstNotNullOfOrNull(::find)
        val target = find(document.root) ?: document.floating.navigation?.let(::find) ?:
            document.floating.miniPlayer?.let(::find) ?: document.overlays.firstNotNullOfOrNull(::find) ?: return false
        if (!target.enabled || event.kind !in target.events) return false
        val text = event.text
        val from = event.from
        val to = event.to
        return when (event.kind) {
            UiEventKind.INPUT, UiEventKind.SUBMIT -> target.kind == UiKind.TEXT_FIELD && text != null &&
                text.length <= 4096 && text.encodeToByteArray().size <= 4096 &&
                text.none { it.isISOControl() } && event.value == null && from == null && to == null
            UiEventKind.CHANGE -> target.kind in setOf(UiKind.SLIDER, UiKind.CHECKBOX, UiKind.VINYL) &&
                event.value?.let { it.isFinite() && it in target.min..target.max &&
                    (target.kind != UiKind.CHECKBOX || it == 0f || it == 1f) } == true &&
                event.text == null && event.from == null && event.to == null
            UiEventKind.REFRESH -> target.kind == UiKind.LAZY_COLUMN && event.text == null &&
                event.value == null && event.from == null && event.to == null
            UiEventKind.REORDER -> target.kind in setOf(UiKind.LAZY_COLUMN, UiKind.LAZY_ROW, UiKind.GRID) &&
                from != null && to != null && from in target.children.indices &&
                to in target.children.indices && from != to && event.text == null && event.value == null
            else -> event.text == null && event.value == null && event.from == null && event.to == null
        }
    }
}

package com.hugo.redmagicisland.core

/** Type de fenêtre réellement utilisé pour l'île. */
enum class IslandWindowType(val label: String) {
    ACCESSIBILITY("TYPE_ACCESSIBILITY_OVERLAY"),
    APPLICATION("TYPE_APPLICATION_OVERLAY"),
}

/**
 * Plan d'affichage : le type accessibilité d'abord (si le service d'accessibilité est connecté),
 * puis le repli overlay classique (si « Afficher par-dessus les autres applis » est autorisé).
 */
fun planWindowTypes(accessibilityConnected: Boolean, canDrawOverlays: Boolean): List<IslandWindowType> {
    val out = ArrayList<IslandWindowType>(2)
    if (accessibilityConnected) out.add(IslandWindowType.ACCESSIBILITY)
    if (canDrawOverlays) out.add(IslandWindowType.APPLICATION)
    return out
}

data class OverlayAttemptResult<H>(
    val usedType: IslandWindowType?,
    val usedHost: H?,
    /** Dernière erreur rencontrée : celle du type utilisé en cas de succès après repli, sinon la dernière tentative. */
    val error: String?,
)

fun errorText(type: IslandWindowType, t: Throwable): String {
    val msg = t.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
    return "${type.label} refusé : ${t.javaClass.simpleName}$msg"
}

/**
 * Message lisible pour un retrait de fenêtre en échec : raison + début de la pile d'appels.
 * Gardé pur (sans Android) pour être testé en JUnit.
 */
fun formatRemovalError(title: String, wmLabel: String, t: Throwable): String {
    val msg = t.message?.takeIf { it.isNotBlank() }?.let { " : $it" } ?: ""
    val frames = try {
        t.stackTraceToString().lineSequence()
            .filter { it.trimStart().startsWith("at ") }
            .take(5)
            .joinToString("\n")
    } catch (_: Throwable) {
        ""
    }
    return buildString {
        append("retrait de '").append(title).append("' (").append(wmLabel).append(") échoué : ")
        append(t.javaClass.simpleName).append(msg)
        if (frames.isNotEmpty()) append("\n").append(frames)
    }
}

/**
 * Exécute le plan dans l'ordre : pour chaque type, demande l'hôte (Context + WindowManager) correspondant,
 * tente l'ajout, et en cas de refus ou d'hôte absent passe au type suivant.
 * Le premier refus est conservé comme [OverlayAttemptResult.error] même si le repli réussit,
 * pour que la Preuve d'affichage montre pourquoi le type accessibilité n'a pas été utilisé.
 */
fun <H> runOverlayPlan(
    plan: List<IslandWindowType>,
    hostFor: (IslandWindowType) -> H?,
    add: (IslandWindowType, H) -> Boolean,
    onError: (IslandWindowType, String) -> Unit = { _, _ -> },
): OverlayAttemptResult<H> {
    var lastError: String? = null
    for (type in plan) {
        val host = hostFor(type)
        if (host == null) {
            val err = "${type.label} indisponible : WindowManager du service absent"
            lastError = err
            onError(type, err)
            continue
        }
        val err: String? = try {
            if (add(type, host)) null else "${type.label} refusé : ajout de fenêtre échoué"
        } catch (t: Throwable) {
            errorText(type, t)
        }
        if (err == null) return OverlayAttemptResult(type, host, lastError)
        lastError = err
        onError(type, err)
    }
    return OverlayAttemptResult(null, null, lastError)
}

/**
 * Le masque de barre d'état est-il vérifié AU-DESSUS de la barre réelle ?
 * null = non vérifiable (masque non posé, ou couches non listées par le service d'accessibilité) :
 * on n'écrit jamais « OK » sans mesure réelle.
 */
fun maskAboveStatusBar(maskLayer: Int?, statusBarLayer: Int?, maskAttached: Boolean): Boolean? = when {
    !maskAttached -> null
    maskLayer != null && statusBarLayer != null -> maskLayer > statusBarLayer
    else -> null
}

/**
 * Ligne honnête « une seule rangée d'icônes ».
 * Elle n'est vraie que si le masque noir opaque est mesuré au-dessus de la barre réelle : la rangée
 * système est alors entièrement recouverte et seule la rangée dessinée par l'île est visible.
 */
fun singleIconRowVerdict(maskAbove: Boolean?, maskAttached: Boolean): String = when {
    maskAbove == true && maskAttached -> "OUI — masque opaque #000000 plein écran au-dessus de la barre réelle (une seule rangée, celle de l'île)"
    maskAbove == false -> "NON — le masque est sous la barre réelle : deux rangées possibles"
    else -> "non vérifié (couches du masque ou de la barre non listées)"
}

/** Verdict honnête de la Preuve d'affichage, calculé à partir de l'état réel de la vue et des couches mesurées. */
data class DisplayVerdict(
    val typeLabel: String,
    /** true seulement si une vue existe, est attachée, visible (isShown) et windowVisibility == VISIBLE. */
    val windowLive: Boolean,
    /** true/false seulement si la fenêtre est réellement affichée ET que les deux couches sont mesurées ; sinon null. */
    val aboveStatusBar: Boolean?,
    val placement: String,
)

/**
 * @param windowVisibility View.VISIBLE = 0, View.INVISIBLE = 4, View.GONE = 8 (valeurs Android).
 * @param islandLayer couche de la fenêtre de l'île lue dans AccessibilityWindowInfo (service d'accessibilité).
 * @param statusBarLayer couche de la fenêtre de la barre d'état lue dans AccessibilityWindowInfo.
 * @param islandSeenByAccessibility true = la sonde du service d'accessibilité voit une fenêtre 'RedMagicIsland'
 *   (même si le service n'a plus de vue suivie : retrait en cours, fenêtre orpheline ou preuve périmée).
 * @param lastRemoveError raison + pile du dernier retrait en échec (null = aucun).
 */
fun computeDisplayVerdict(
    islandEnabled: Boolean,
    hasView: Boolean,
    attached: Boolean,
    shown: Boolean,
    windowVisibility: Int,
    type: IslandWindowType?,
    forceBelowStatusBar: Boolean,
    lastError: String?,
    statusBarVisible: Boolean?,
    islandLayer: Int?,
    statusBarLayer: Int?,
    hasMask: Boolean,
    islandSeenByAccessibility: Boolean = false,
    lastRemoveError: String? = null,
): DisplayVerdict {
    val rawTypeLabel = when (type) {
        IslandWindowType.ACCESSIBILITY -> "TYPE_ACCESSIBILITY_OVERLAY (accessibilité)"
        IslandWindowType.APPLICATION -> "TYPE_APPLICATION_OVERLAY (classique)"
        null -> "aucune"
    }
    val live = hasView && attached && shown && windowVisibility == 0
    // « Au-dessus de la barre d'état » n'est mesuré que par les couches réelles lues par le service
    // d'accessibilité, et seulement pour une fenêtre d'accessibilité réellement affichée.
    val layersMeasured = live && islandLayer != null && statusBarLayer != null
    val measuredAbove: Boolean? = when {
        !live -> null
        type == IslandWindowType.ACCESSIBILITY && forceBelowStatusBar -> false
        type == IslandWindowType.ACCESSIBILITY && layersMeasured -> islandLayer!! > statusBarLayer!!
        else -> null
    }
    val overStatus = type == IslandWindowType.ACCESSIBILITY && !forceBelowStatusBar
    // Une fenêtre d'île vue par la sonde ne doit JAMAIS être présentée comme « aucune fenêtre ».
    val seenWithoutView = !hasView && islandSeenByAccessibility
    val typeLabel = when {
        hasView -> rawTypeLabel
        seenWithoutView -> "fenêtre d'île vue par l'accessibilité (non suivie par le service)"
        else -> "aucune"
    }
    val placement = when {
        seenWithoutView -> buildString {
            if (islandEnabled) {
                append("fenêtre d'île encore vue par l'accessibilité (couche ${islandLayer ?: "?"}) sans vue suivie par le service")
            } else {
                append("île désactivée, mais fenêtre d'île encore vue par l'accessibilité (couche ${islandLayer ?: "?"})")
            }
            if (!lastRemoveError.isNullOrBlank()) append(" — retrait en échec : $lastRemoveError")
            else append(" — retrait non confirmé")
        }
        !hasView && !islandEnabled -> "île désactivée (aucune fenêtre)"
        !hasView && lastError != null -> "échec d'affichage : $lastError"
        !hasView -> "aucune fenêtre (île masquée ou service arrêté)"
        !attached -> "fenêtre créée mais pas attachée à l'écran"
        type == IslandWindowType.ACCESSIBILITY && forceBelowStatusBar ->
            "sous la barre d'état (repli vérifié : la fenêtre d'accessibilité reste sous la barre)"
        overStatus -> when (measuredAbove) {
            true -> buildString {
                append("au-dessus de la barre d'état (accessibilité, couche $islandLayer > couche barre $statusBarLayer)")
                if (statusBarVisible == false) append(" — barre d'état déjà masquée par le système")
                else if (hasMask) append(" — barre réelle recouverte par un masque noir")
            }
            false -> "SOUS la barre d'état (couche île $islandLayer ≤ couche barre $statusBarLayer)"
            null -> "type accessibilité : ordre des couches non vérifié (île=${islandLayer ?: "?"}, barre=${statusBarLayer ?: "?"})"
        }
        else -> if (statusBarVisible == false) "en haut de l'écran (barre d'état masquée par le système)"
        else "sous la barre d'état (repli visible, pas par-dessus)"
    }
    return DisplayVerdict(
        typeLabel = typeLabel,
        windowLive = live,
        aboveStatusBar = measuredAbove,
        placement = placement,
    )
}

/**
 * Statut et texte honnêtes d'un module de diagnostic (v1.3.0).
 * - « immersif » et « flou » ne sont pas utilisés par l'appli : jamais de KO rouge, mais
 *   « Non utilisé » avec l'explication ;
 * - un ordre de couches que l'accessibilité ne liste pas est « Non vérifiable », jamais KO rouge ;
 * - seuls les vrais échecs critiques restent en KO rouge.
 */
fun diagStatusFor(
    id: String,
    ok: Boolean,
    critical: Boolean,
    value: String,
    displayMode: IslandDisplayMode,
): Pair<DiagStatus, String> {
    return when (id) {
        "immersif" -> DiagStatus.NOT_USED to
            "Non utilisé dans ce mode : la barre d'état réelle est masquée par la bande noire de l'île et la rangée est redessinée autour d'elle. Le mode immersif système (policy_control) n'est pas nécessaire."
        "flou" -> DiagStatus.NOT_USED to
            (if (ok) "Non utilisé : le thème Verre est dessiné par l'application (aucun flou d'arrière-plan système)."
            else "Non utilisé : le thème Verre est dessiné par l'application ; le flou système est indisponible, sans effet sur l'île.")
        "masque" -> when {
            ok -> DiagStatus.OK to value
            value.startsWith("non vérifi", ignoreCase = true) || value.startsWith("non list", ignoreCase = true) ->
                DiagStatus.UNVERIFIED to ("Non vérifiable ici : $value")
            else -> if (critical) DiagStatus.FAIL to value else DiagStatus.INFO to value
        }
        else -> when {
            ok -> DiagStatus.OK to value
            critical -> DiagStatus.FAIL to value
            else -> DiagStatus.INFO to value
        }
    }
}

/**
 * Masquage automatique en plein écran (v1.3.0) : jamais quand une activité est en cours
 * (navigation, musique, minuteur, appel, enregistrement…), jamais quand le tiroir de
 * notifications est ouvert, et seulement après deux détections consécutives (anti-clignotement).
 */
fun shouldAutoHideFullscreen(
    preferenceEnabled: Boolean,
    fullscreenDetected: Boolean,
    consecutiveDetections: Int,
    activeActivities: Int,
    shadeOpen: Boolean,
): Boolean = preferenceEnabled && fullscreenDetected && consecutiveDetections >= 2 &&
    activeActivities == 0 && !shadeOpen

package com.hugo.redmagicisland.ui

import android.Manifest
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandSize
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.ModuleDiag
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.core.StatusMode
import com.hugo.redmagicisland.data.Repository
import android.provider.Settings
import androidx.compose.runtime.collectAsState
import com.hugo.redmagicisland.overlay.IslandView
import com.hugo.redmagicisland.service.IslandAccessibilityService
import com.hugo.redmagicisland.service.IslandNotificationsListener
import com.hugo.redmagicisland.service.IslandService
import com.hugo.redmagicisland.util.SystemActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Fond = Color(0xFF0A0C12)
private val Carte = Color(0xFF151A28)
private val Carte2 = Color(0xFF1C2335)
private val Accent = Color(0xFF5AC8FA)
private val Vert = Color(0xFF34D399)
private val Rouge = Color(0xFFFF5A5F)
private val Orange = Color(0xFFFFB020)
private val Texte = Color(0xFFFFFFFF)
private val TexteDoux = Color(0xFFC9D2E0)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_DIAG = "open_diag"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repository.init(applicationContext)
        val openDiag = intent?.getBooleanExtra(EXTRA_OPEN_DIAG, false) ?: false
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Fond, surface = Carte)) {
                IslandApp(openDiag)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Repository.init(applicationContext)
        if (Prefs.islandEnabled) IslandService.start(applicationContext)
        Repository.refreshStatus()
        Repository.runDiagnostics()
    }
}

// =================================================================================================

@Composable
fun IslandApp(openDiag: Boolean) {
    var tab by remember { mutableIntStateOf(if (openDiag) 2 else 0) }
    var refresh by remember { mutableIntStateOf(0) }
    val diag by Repository.diag.collectAsState()
    val broken by Repository.broken.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                Repository.refreshStatus()
                Repository.runDiagnostics()
                refresh++
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Box(Modifier.fillMaxSize().background(Fond)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> HomeTab(refresh, onRefresh = { refresh++ }, goTo = { tab = it })
                    1 -> ReglagesTab(refresh, onRefresh = { refresh++ })
                    2 -> DiagTab(diag, refresh, onRefresh = { refresh++ })
                    else -> AideTab()
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF10131E)).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val tabs = listOf("Accueil", "Réglages", "Diagnostic", "Aide")
                tabs.forEachIndexed { i, label ->
                    val sel = tab == i
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (sel) Accent.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { tab = i }.padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = if (sel) Accent else TexteDoux, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

// =================================================================================================
// Accueil
// =================================================================================================

@Composable
private fun HomeTab(refresh: Int, onRefresh: () -> Unit, goTo: (Int) -> Unit) {
    val ctx = LocalContext.current
    val broken by Repository.broken.collectAsState()
    var enabled by remember { mutableStateOf(Prefs.islandEnabled) }
    var demo by remember { mutableStateOf(Prefs.demoMode) }
    var message by remember { mutableStateOf<String?>(null) }

    // L'interrupteur suit l'intention de Hugo (Prefs), pas l'état du service : si le système
    // arrête le service, l'interrupteur reste allumé et l'appli relance le service.
    // Seul Hugo peut changer Prefs.islandEnabled (jamais le service, même après un échec d'affichage).
    LaunchedEffect(refresh) { enabled = Prefs.islandEnabled }
    LaunchedEffect(enabled) {
        while (enabled) {
            if (!IslandService.isRunning) {
                IslandService.start(ctx)
            }
            delay(1500)
            onRefresh()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Red Magic Island", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Texte)
        Text("Dynamic Island noir opaque façon Apple, avec thèmes et arrangements, pour ton RedMagic 11 Pro.", color = TexteDoux, fontSize = 15.sp)

        if (broken.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF3A1418)).padding(14.dp)) {
                Column {
                    Text("Compatibilité", color = Rouge, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(IslandService.ALERT_TEXT, color = Texte, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    broken.forEach { Text("• $it", color = Texte, fontSize = 14.sp) }
                }
            }
        }

        CarteCol {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Afficher l'île", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
                    Text(
                        when {
                            !enabled -> "Île désactivée"
                            IslandService.isRunning && IslandService.displayProof.windowLive ->
                                "Île active — " + IslandService.displayProof.placement
                            IslandService.isRunning && !IslandService.displayProof.lastError.isNullOrBlank() ->
                                "Service lancé, affichage impossible pour l'instant : " + IslandService.displayProof.lastError
                            IslandService.isRunning -> "Service lancé, fenêtre en attente d'affichage"
                            else -> "Démarrage… relance du service"
                        },
                        color = TexteDoux, fontSize = 13.sp,
                    )
                }
                Switch(checked = enabled, onCheckedChange = { on ->
                    Prefs.islandEnabled = on
                    if (on) {
                        if (!Settings.canDrawOverlays(ctx) && !SystemActions.hasAccessibilityEnabled(ctx)) {
                            message = "Autorise « Afficher par-dessus les autres applis » (onglet Réglages)."
                        }
                        IslandService.start(ctx)
                    } else {
                        Prefs.hiddenByUser = false
                        IslandService.stop(ctx)
                    }
                    enabled = on
                    Repository.runDiagnostics()
                    onRefresh()
                })
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mode démo", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Texte)
                    Text("Injecte les données de ta capture : 22:48, 144Hz, 3 notifications, 83.4 KB/s, 23 %, « Rebel Yell – Billy Idol ».", color = TexteDoux, fontSize = 13.sp)
                }
                Switch(checked = demo, onCheckedChange = { on ->
                    Prefs.demoMode = on
                    DemoData.reset()
                    Repository.refreshStatus()
                    Repository.runDiagnostics()
                    demo = on
                    onRefresh()
                })
            }
            if (demo) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        Repository.pushDemoNotification(ctx)
                        onRefresh()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Simuler une notification (étire l'île 4 s)", color = Accent, fontSize = 13.sp) }
            }
            message?.let { Text(it, color = Orange, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        }

        CarteCol {
            Text("Aperçu en direct", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(10.dp))
            IslandPreview(ctx, refresh)
        }

        CarteCol {
            Text("Autorisations", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(8.dp))
            val overlay = Settings.canDrawOverlays(ctx)
            val a11y = SystemActions.hasAccessibilityEnabled(ctx)
            val listener = IslandNotificationsListener.hasAccess(ctx)
            val batt = SystemActions.isIgnoringBattery(ctx)
            PermLine("Affichage par-dessus les autres applis", overlay, "Accordée", "Manquante")
            PermLine("Affichage au-dessus de la barre d'état (accessibilité)", a11y, "Accordé", "Manquant")
            PermLine("Accès aux notifications", listener, "Accordé", "Manquant")
            PermLine("Batterie sans restriction", batt, "Accordée", "Manquante")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { goTo(1) }, modifier = Modifier.fillMaxWidth()) {
                Text("Ouvrir les réglages guidés", color = Accent)
            }
        }
    }
}

@Composable
private fun IslandPreview(ctx: Context, refresh: Int) {
    var pvState by remember { mutableStateOf(IslandState.COLLAPSED) }
    var pvFrac by remember { mutableStateOf(0f) }
    var pvTwo by remember { mutableStateOf(false) }
    val theme = remember(refresh) { Prefs.theme }
    val arrangement = remember(refresh) { Prefs.arrangement }
    val sizeChoice = remember(refresh) { Prefs.islandSize }
    val rim = remember(refresh) { Prefs.rimThicknessDp }
    val snap = remember(refresh) { DemoData.snapshot(ctx) }
    val notifs = remember(refresh) { DemoData.notifications(ctx) }
    val backdrop = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(22.dp))
        .background(Brush.linearGradient(listOf(Color(0xFFE8EEF7), Color(0xFFB9C7DC), Color(0xFF7F93AE))))

    Box(backdrop) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0xCCFF7A59), radius = size.width * 0.22f, center = Offset(size.width * 0.16f, size.height * 0.60f))
            drawCircle(Color(0xCC5AC8FA), radius = size.width * 0.20f, center = Offset(size.width * 0.84f, size.height * 0.78f))
            drawCircle(Color(0x66FFFFFF), radius = size.width * 0.10f, center = Offset(size.width * 0.56f, size.height * 0.30f))
        }
        // Texte blanc sous l'île : prouve qu'il ne se lit jamais à travers la capsule.
        Text(
            "Aide\nUtiliser l'île",
            color = Texte,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 14.dp, top = 70.dp),
        )
        AndroidView(
            factory = { c -> IslandView(c).apply { previewMode = true; host = null; shaderEnabled = false } },
            modifier = Modifier.fillMaxSize(),
            update = { v ->
                v.previewMode = true
                v.shaderEnabled = false
                v.snapshot = snap
                v.media = DemoData.media(ctx)
                v.notifications = notifs
                v.theme = theme
                v.arrangement = arrangement
                v.sizeScale = sizeChoice.scale
                v.rimThicknessDp = rim
                v.blurEnabled = false
                v.previewTwoIslands = pvTwo
                v.previewState = pvState
                v.previewExpansion = pvFrac
                v.refreshData()
            },
        )
    }
    Spacer(Modifier.height(8.dp))
    Text("${theme.label} · ${arrangement.label} · ${sizeChoice.label}", color = Texte, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        SmallBtn("Repliée", Modifier.weight(1f)) { pvState = IslandState.COLLAPSED; pvFrac = 0f; pvTwo = false }
        SmallBtn("Barre", Modifier.weight(1f)) { pvState = IslandState.STATUS; pvFrac = 1f; pvTwo = false }
        SmallBtn("Média", Modifier.weight(1f)) { pvState = IslandState.MEDIA; pvFrac = 1f; pvTwo = false }
        SmallBtn("Notif", Modifier.weight(1f)) { pvState = IslandState.NOTIFICATION; pvFrac = 1f; pvTwo = false }
        SmallBtn("Deux îles", Modifier.weight(1.2f)) { pvState = IslandState.MEDIA; pvFrac = 1f; pvTwo = true }
    }
    Spacer(Modifier.height(6.dp))
    Text("Aperçu avec les données de démo, sur fond clair et texte blanc (rien ne doit se lire à travers).", color = TexteDoux, fontSize = 12.sp)
}

// =================================================================================================
// Réglages
// =================================================================================================

@Composable
private fun ReglagesTab(refresh: Int, onRefresh: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var message by remember { mutableStateOf<String?>(null) }
    val overlay = Settings.canDrawOverlays(ctx)
    val listener = IslandNotificationsListener.hasAccess(ctx)
    val batt = SystemActions.isIgnoringBattery(ctx)
    val writeSecure = SystemActions.hasWriteSecure(ctx)
    val a11yEnabled = SystemActions.hasAccessibilityEnabled(ctx)
    val a11yConnected = IslandAccessibilityService.connected
    val phone = SystemActions.hasPhoneState(ctx)
    val bt = SystemActions.hasBluetoothConnect(ctx)
    val mode = remember(refresh) { mutableStateOf(Prefs.statusMode) }
    var styleVersion by remember { mutableIntStateOf(0) }
    val theme = remember(refresh, styleVersion) { Prefs.theme }
    val arrangement = remember(refresh, styleVersion) { Prefs.arrangement }
    val size = remember(refresh, styleVersion) { Prefs.islandSize }
    val rim = remember(refresh, styleVersion) { Prefs.rimThicknessDp }
    val haptic = remember(refresh, styleVersion) { Prefs.hapticEnabled }
    val autoHideFs = remember(refresh, styleVersion) { Prefs.autoHideFullscreen }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onRefresh() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Réglages", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Texte)

        CarteCol {
            Text("Apparence et disposition", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(2.dp))
            Text("Chaque choix est mémorisé et appliqué tout de suite à l'île réelle. L'aperçu en bas montre les 5 états.", color = TexteDoux, fontSize = 12.sp)

            Spacer(Modifier.height(8.dp))
            Text("Thème d'apparence", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            IslandTheme.values().forEach { th ->
                ModeLine(th.label, th.desc, theme == th) {
                    Prefs.theme = th; styleVersion++; IslandService.onStyleChanged(); onRefresh()
                }
            }

            Spacer(Modifier.height(6.dp))
            Text("Arrangement de la zone haute", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            IslandArrangement.values().forEach { ar ->
                ModeLine(ar.label, ar.desc, arrangement == ar) {
                    Prefs.arrangement = ar; styleVersion++; IslandService.onStyleChanged(); onRefresh()
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Taille de l'île", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IslandSize.values().forEach { sz ->
                    ChoiceChip(sz.label, size == sz, Modifier.weight(1f)) {
                        Prefs.islandSize = sz; styleVersion++; IslandService.onStyleChanged(); onRefresh()
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Épaisseur du liseré", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0.8f to "Fine", 1.1f to "Normale", 1.6f to "Épaisse", 2.2f to "Très ép.").forEach { (v, lbl) ->
                    ChoiceChip(lbl, kotlin.math.abs(rim - v) < 0.06f, Modifier.weight(1f)) {
                        Prefs.rimThicknessDp = v; styleVersion++; IslandService.onStyleChanged(); onRefresh()
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            SwitchRow(
                "Retour haptique",
                "Léger retour au toucher à l'ouverture et à la fermeture de l'île.",
                haptic,
            ) { on ->
                Prefs.hapticEnabled = on; styleVersion++; IslandService.onStyleChanged(); onRefresh()
            }
            SwitchRow(
                "Masquer l'île en plein écran",
                "Jeu, vidéo ou plein écran immersif : l'île s'efface, puis revient à la sortie. Détecté par les fenêtres du service d'accessibilité (barre d'état absente + appli plein écran), sans lire aucun texte. Si la détection se trompe, désactive cette option pour garder l'île ; l'action « Masquer » de la notification reste un masquage manuel.",
                autoHideFs,
            ) { on ->
                Prefs.autoHideFullscreen = on; styleVersion++; IslandService.onStyleChanged(); onRefresh()
            }

            Spacer(Modifier.height(10.dp))
            Text("Aperçu en direct", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            StylePreview(ctx, theme, arrangement, size, rim, refresh, styleVersion)
        }

        CarteCol {
            Text("1. Autorisations indispensables", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(4.dp))
            PermRow(
                "Affichage par-dessus les autres applis",
                "Sans elle, l'île ne peut pas se poser sur les autres applis.",
                overlay, "Ouvrir",
            ) { SystemActions.openOverlaySettings(ctx) }
            PermRow(
                "Accès aux notifications",
                "Lit les icônes de notifications et les lecteurs média (Spotify, YouTube…).",
                listener, "Ouvrir",
            ) { SystemActions.openNotificationListenerSettings(ctx) }
            PermRow(
                "Batterie sans restriction",
                "Empêche RedMagic OS de tuer l'île quand l'écran est éteint.",
                batt, "Ouvrir",
            ) { SystemActions.openBatterySettings(ctx) }
        }

        CarteCol {
            Text("2. Démarrage auto et gel (RedMagic OS)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            Text(
                "Dans les réglages RedMagic : autorise le démarrage automatique de Red Magic Island, " +
                    "passe-la en « aucune restriction » d'économie de batterie, et verrouille-la dans les applis récentes " +
                    "(glisse son icône vers le bas ou appuie sur le cadenas).",
                color = TexteDoux, fontSize = 14.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val ok = SystemActions.openRedMagicAutoStart(ctx)
                    if (!ok) message = "Écran RedMagic introuvable : ouvre Réglages > Applications > Démarrage auto."
                }, modifier = Modifier.weight(1f)) { Text("Démarrage auto", color = Accent, fontSize = 13.sp) }
                OutlinedButton(onClick = { SystemActions.openAppDetails(ctx) }, modifier = Modifier.weight(1f)) { Text("Infos de l'appli", color = Accent, fontSize = 13.sp) }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { SystemActions.openBatterySettings(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Optimisation de la batterie", color = Accent)
            }
        }

        CarteCol {
            Text("3. Affichage au-dessus de la barre d'état (accessibilité)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            Text(
                "Mesuré sur ton RedMagic 11 Pro (REDMAGICOS11.5.9MR1_EA) : la fenêtre d'overlay classique " +
                    "(TYPE_APPLICATION_OVERLAY) est dessinée SOUS la barre d'état, et policy_control=immersive.status=* " +
                    "est ignoré par SystemUI. L'appli utilise donc un service d'accessibilité : il autorise une fenêtre " +
                    "TYPE_ACCESSIBILITY_OVERLAY (couche 31, au-dessus de la barre d'état) et recouvre la vraie barre " +
                    "d'état par un masque NOIR OPAQUE #000000 plein écran (hauteur exacte de la barre, aucun trou) : une seule rangée d'icônes, celle de l'île. " +
                    "Si ce type de fenêtre est refusé, l'appli se replie automatiquement sur l'overlay classique placé " +
                    "SOUS la barre d'état : l'île reste visible, mais pas par-dessus.",
                color = TexteDoux, fontSize = 14.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    a11yConnected -> "Service d'accessibilité : connecté ✓"
                    a11yEnabled -> "Service d'accessibilité : coché mais pas encore connecté (relance l'appli ou éteins/rallume l'écran)"
                    else -> "Service d'accessibilité : non activé — l'île sera placée SOUS la barre d'état"
                },
                color = if (a11yConnected) Vert else Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    SystemActions.openAccessibilitySettings(ctx)
                    message = "Réglages → Accessibilité → Red Magic Island : active le service. S'il est grisé : Paramètres → Applications → Red Magic Island → ⋮ → Autoriser les paramètres restreints."
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF06121C)),
            ) { Text("Ouvrir Accessibilité", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Text("Ou active-le une fois par adb (PC branché, débogage USB activé) :", color = Texte, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            CmdBox(SystemActions.ADB_ACCESSIBILITY) { clipboard.setText(AnnotatedString(SystemActions.ADB_ACCESSIBILITY)); message = "Commandes copiées." }
            Spacer(Modifier.height(6.dp))
            Text(
                "Si tu utilises déjà un autre service d'accessibilité (TalkBack, gestionnaire de mots de passe…), la 2e commande remplace la liste : préfère alors le commutateur dans Réglages → Accessibilité. " +
                    "Le service ne lit aucun texte et n'agit sur aucune autre application.",
                color = TexteDoux, fontSize = 12.sp,
            )
        }

        CarteCol {
            Text("4. Barre d'état : couverture ou mode immersif système", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            Text(
                "Le mode immersif système (policy_control) est conservé mais il est IGNORÉ par REDMAGICOS sur ce téléphone : " +
                    "le Diagnostic ne le marque OK que si la barre d'état est réellement masquée. Dans tous les cas, l'île est " +
                    "recouverte par le masque du service d'accessibilité (section 3).",
                color = TexteDoux, fontSize = 14.sp,
            )
            Spacer(Modifier.height(8.dp))
            ModeLine("Couverture", "L'île étirée couvre toute la largeur et cache les icônes système en dessous. Repliée, tes icônes système restent visibles aux coins.", mode.value == StatusMode.COVER) {
                Prefs.statusMode = StatusMode.COVER; mode.value = StatusMode.COVER
            }
            ModeLine("Immersif (recommandé)", "La vraie barre d'état est masquée avec Settings.Global (policy_control immersive.status=*). L'île est alors seule en haut. Demande une permission accordée une fois par adb, sans root.", mode.value == StatusMode.IMMERSIVE) {
                Prefs.statusMode = StatusMode.IMMERSIVE; mode.value = StatusMode.IMMERSIVE
            }
            Spacer(Modifier.height(10.dp))
            Text("Commande à lancer une fois depuis un PC (câble USB, débogage USB activé) :", color = Texte, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            CmdBox(SystemActions.ADB_IMMERSIVE) { clipboard.setText(AnnotatedString(SystemActions.ADB_IMMERSIVE)); message = "Commande copiée." }
            Spacer(Modifier.height(6.dp))
            Text(
                if (writeSecure) "Permission WRITE_SECURE_SETTINGS : accordée." else "Permission WRITE_SECURE_SETTINGS : pas encore accordée.",
                color = if (writeSecure) Vert else Orange, fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { message = SystemActions.applyImmersive(ctx); Repository.runDiagnostics(); onRefresh() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF06121C)),
                ) { Text("Appliquer l'immersif", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { message = SystemActions.restoreStatusBar(ctx); Repository.runDiagnostics(); onRefresh() },
                    modifier = Modifier.weight(1f),
                ) { Text("Restaurer la barre", color = Accent, fontSize = 13.sp) }
            }
        }

        CarteCol {
            Text("5. Autorisations Android complémentaires", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(4.dp))
            Text("Elles servent aux modules optionnels. Si elles manquent, l'île marche quand même : le bloc concerné disparaît.", color = TexteDoux, fontSize = 13.sp)
            PermRow("Notifications (alertes)", "Pour la notification persistante et l'alerte de compatibilité.", SystemActions.hasPostNotifications(ctx), "Autoriser") {
                permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
            PermRow("Lecture de l'état du téléphone", "Pour les barres de signal cellulaire (READ_PHONE_STATE).", phone, "Autoriser") {
                permLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
            }
            PermRow("Bluetooth", "Pour l'icône Bluetooth (BLUETOOTH_CONNECT).", bt, "Autoriser") {
                permLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
            }
        }

        message?.let {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Carte2).padding(12.dp)) {
                Text(it, color = Texte, fontSize = 14.sp)
            }
        }
    }
}

// =================================================================================================
// Diagnostic
// =================================================================================================

@Composable
private fun DiagTab(diag: List<ModuleDiag>, refresh: Int, onRefresh: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val broken by Repository.broken.collectAsState()
    val info = remember(refresh) { SystemActions.deviceInfo(ctx) }
    val proof = remember(refresh) { IslandService.displayProof }
    // À l'ouverture de l'onglet, force une preuve fraîche (sinon elle peut dater d'avant l'affichage).
    LaunchedEffect(Unit) {
        IslandService.refreshDisplayProofNow()
        delay(900)
        Repository.runDiagnostics()
        onRefresh()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Diagnostic", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Texte)
        Text("Testé au démarrage, à chaque allumage d'écran et une fois par heure.", color = TexteDoux, fontSize = 13.sp)

        if (broken.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF3A1418)).padding(14.dp)) {
                Column {
                    Text(IslandService.ALERT_TEXT, color = Texte, fontSize = 15.sp)
                    Spacer(Modifier.height(6.dp))
                    broken.forEach { Text("• $it", color = Texte, fontSize = 14.sp) }
                }
            }
        }

        Button(
            onClick = {
                scope.launch {
                    Repository.refreshStatus()
                    Repository.runDiagnostics()
                    IslandService.refreshDisplayProofNow()
                    delay(700)
                    Repository.runDiagnostics()
                    onRefresh()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF06121C)),
        ) { Text("Relancer le diagnostic", fontWeight = FontWeight.Bold) }

        CarteCol {
            Text("Preuve d'affichage", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(2.dp))
            Text(
                "Mesurée sur la vraie fenêtre et les vraies couches, pas sur le seul appel wm.addView.",
                color = TexteDoux, fontSize = 12.sp,
            )
            Spacer(Modifier.height(6.dp))
            proof.lines().forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(k, color = TexteDoux, fontSize = 12.sp, modifier = Modifier.width(170.dp))
                    Text(v, color = Texte, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        CarteCol {
            Text("Modules", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            if (diag.isEmpty()) Text("Aucun test pour le moment.", color = TexteDoux, fontSize = 14.sp)
            diag.forEach { d -> DiagLine(d) }
        }

        CarteCol {
            Text("Téléphone", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            info.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(k, color = TexteDoux, fontSize = 13.sp, modifier = Modifier.width(190.dp))
                    Text(v, color = Texte, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun DiagLine(d: ModuleDiag) {
    val color = if (d.ok) Vert else if (d.critical) Rouge else Orange
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.label, color = Texte, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (!d.critical) Text("  optionnel", color = Orange, fontSize = 11.sp)
            }
            Text(if (d.ok) "OK — ${d.value}" else "KO — ${d.value}", color = if (d.ok) TexteDoux else color, fontSize = 13.sp)
        }
        Text(if (d.ok) "OK" else "KO", color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

// =================================================================================================
// Aide
// =================================================================================================

@Composable
private fun AideTab() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Aide", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Texte)
        CarteCol {
            Text("Utiliser l'île", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Repliée, l'île est une petite capsule noire opaque, sans aucun texte ni icône (au plus une mini pochette si une musique joue).",
                "Un appui l'étire sur place : barre d'état (heure, fréquence, notifications, Bluetooth, alarme, vibreur, vitesse réseau, Wi-Fi, signal, batterie), carte média si un lecteur joue, ou carte notification selon l'arrangement choisi.",
                "Re-appui sur l'île, glissement vers le haut, ou appui n'importe où ailleurs sur l'écran : l'île se replie. Retour haptique léger à l'ouverture et à la fermeture (désactivable dans Réglages).",
                "Carte musique : lecture/pause, précédent, suivant, barre de progression (appui ou glissement pour avancer). En mode large, la cloche bascule vers la barre d'état ; sinon un appui sur la carte le fait.",
                "Carte notification : icône de l'appli, nom, titre, extrait et actions si la notification en fournit (Répondre, Ouvrir…). Elle s'affiche seule quelques secondes à l'arrivée d'une notification, puis l'île se replie. Les autres notifications s'empilent en points ou en « +N ».",
                "Arrangement « Deux îles » : la pilule porte une activité, un cercle détaché porte la seconde. Un glissement horizontal (ou un appui sur le cercle) passe de l'une à l'autre.",
                "Thèmes dans Réglages : « Noir Apple » (noir profond opaque, liseré net, texte blanc — défaut), « Verre » (verre noir profond, réfraction de bord, reflets discrets), « Néon » (corps noir, bord et accents cyan/violet, texte blanc).",
                "Arrangements dans Réglages : « Barre noire intégrée », « Île seule » (les icônes de la bande se réduisent en points quand l'île s'étire), « Priorité notifications », « Deux îles ». Taille de l'île et épaisseur du liseré réglables, avec aperçu en direct.",
                "Plein écran (jeu, vidéo, immersif) : l'île se masque automatiquement et revient à la sortie. Option « Masquer l'île en plein écran » dans Réglages pour la garder.",
                "La notification « Red Magic Island » permet de masquer, afficher ou arrêter l'île sans ouvrir l'appli.",
                "L'île disparaît quand l'écran est éteint ou verrouillé, et se replace en rotation. La barre d'état réelle est toujours recouverte par un masque noir opaque : une seule rangée d'icônes à l'écran, celle de l'île.",
            ).forEach { Text("• $it", color = TexteDoux, fontSize = 14.sp, modifier = Modifier.padding(vertical = 3.dp)) }
        }
        CarteCol {
            Text("Si une mise à jour de RedMagic OS casse quelque chose", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            Text(
                "L'appli ne plante pas. Le module en panne passe à KO dans l'onglet Diagnostic, un bandeau rouge apparaît ici " +
                    "et une notification prévient. Le texte à transmettre à Freebuff s'affiche avec la liste des modules cassés.",
                color = TexteDoux, fontSize = 14.sp,
            )
        }
        CarteCol {
            Text("Limites connues", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Texte)
            Spacer(Modifier.height(6.dp))
            Text(
                "• Aucun flou d'arrière-plan système n'est utilisé : le thème « Verre » dessine sa réfraction de bord par shader AGSL sur son propre contenu, sans jamais laisser lire l'appli derrière.\n" +
                    "• La détection du plein écran se base sur les fenêtres du service d'accessibilité (barre d'état absente + appli plein écran) ; si une appli cache sa barre sans être en plein écran, désactive l'option dans Réglages.\n" +
                    "• La carte notification lit le titre, le texte et les actions fournis par les notifications ; certaines applis masquent leur contenu tant que l'écran est verrouillé.\n" +
                    "• Le mode immersif système (policy_control) reste ignoré par REDMAGICOS : le masque noir de l'île est la solution, pas policy_control.",
                color = TexteDoux, fontSize = 14.sp,
            )
        }
    }
}

// =================================================================================================
// Aperçu des réglages (thème, arrangement, taille, liseré)
// =================================================================================================

@Composable
private fun StylePreview(
    ctx: Context,
    theme: IslandTheme,
    arrangement: IslandArrangement,
    sizeChoice: IslandSize,
    rim: Float,
    refresh: Int,
    styleVersion: Int,
) {
    var pvState by remember(styleVersion, refresh) { mutableStateOf(IslandState.COLLAPSED) }
    var pvFrac by remember(styleVersion, refresh) { mutableStateOf(0f) }
    var pvTwo by remember(styleVersion, refresh) { mutableStateOf(false) }
    val snap = remember(refresh) { DemoData.snapshot(ctx) }
    val notifs = remember(refresh) { DemoData.notifications(ctx) }
    val backdrop = Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(18.dp))
        .background(Brush.linearGradient(listOf(Color(0xFFE9EFF8), Color(0xFFB7C5D9), Color(0xFF7F92AC))))

    Box(backdrop) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0xCCFF7A59), radius = size.width * 0.22f, center = Offset(size.width * 0.16f, size.height * 0.62f))
            drawCircle(Color(0xCC5AC8FA), radius = size.width * 0.20f, center = Offset(size.width * 0.84f, size.height * 0.78f))
        }
        Text(
            "Aide\nUtiliser l'île",
            color = Texte,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 14.dp, top = 74.dp),
        )
        AndroidView(
            factory = { c -> IslandView(c).apply { previewMode = true; host = null; shaderEnabled = false } },
            modifier = Modifier.fillMaxSize(),
            update = { v ->
                v.previewMode = true
                v.shaderEnabled = false
                v.snapshot = snap
                v.media = DemoData.media(ctx)
                v.notifications = notifs
                v.theme = theme
                v.arrangement = arrangement
                v.sizeScale = sizeChoice.scale
                v.rimThicknessDp = rim
                v.blurEnabled = false
                v.previewTwoIslands = pvTwo
                v.previewState = pvState
                v.previewExpansion = pvFrac
                v.refreshData()
            },
        )
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallBtn("Repliée", Modifier.weight(1f)) { pvState = IslandState.COLLAPSED; pvFrac = 0f; pvTwo = false }
        SmallBtn("Barre", Modifier.weight(1f)) { pvState = IslandState.STATUS; pvFrac = 1f; pvTwo = false }
        SmallBtn("Média", Modifier.weight(1f)) { pvState = IslandState.MEDIA; pvFrac = 1f; pvTwo = false }
        SmallBtn("Notif", Modifier.weight(1f)) { pvState = IslandState.NOTIFICATION; pvFrac = 1f; pvTwo = false }
        SmallBtn("2 îles", Modifier.weight(1f)) { pvState = IslandState.MEDIA; pvFrac = 1f; pvTwo = true }
    }
}

// =================================================================================================
// Petits composants
// =================================================================================================

@Composable
private fun ChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) Accent.copy(alpha = 0.24f) else Carte2)
            .clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Accent else Texte, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Texte, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(desc, color = TexteDoux, fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CarteCol(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Carte).padding(14.dp),
        content = content,
    )
}

@Composable
private fun PermLine(title: String, ok: Boolean, okText: String, koText: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Vert else Rouge))
        Spacer(Modifier.width(10.dp))
        Text(title, color = Texte, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(if (ok) okText else koText, color = if (ok) Vert else Rouge, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PermRow(title: String, desc: String, ok: Boolean, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Texte, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(desc, color = TexteDoux, fontSize = 13.sp)
            Text(if (ok) "✓ Accordée" else "✗ Manquante", color = if (ok) Vert else Rouge, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(8.dp))
        if (ok) OutlinedButton(onClick = onAction) { Text("Vérifier", color = Accent, fontSize = 13.sp) }
        else Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF06121C)),
        ) { Text(action, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
    }
}

@Composable
private fun ModeLine(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 3.dp).size(16.dp).clip(CircleShape).background(if (selected) Accent else Color(0xFF3A4258)), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF06121C)))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = Texte, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(desc, color = TexteDoux, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CmdBox(cmd: String, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF060910)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(cmd, color = Color(0xFF9BE7A8), fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text("Copier", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onCopy).padding(4.dp))
    }
}

@Composable
private fun SmallBtn(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(Carte2).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Texte, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

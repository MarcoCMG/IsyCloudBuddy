package fr.sos82.isycloudbuddy.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.sos82.isycloudbuddy.BuildConfig
import fr.sos82.isycloudbuddy.CrashGuard
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Accueil", Icons.Filled.Home),
    PRODUCTION("Production", Icons.Filled.SolarPower),
    BATTERIES("Batteries", Icons.Filled.BatteryChargingFull),
    // Module Borne dédié (v0.3.13) : visible seulement si une
    // borne est découverte sur la centrale.
    EVSE("Borne", Icons.Filled.ElectricCar),
    // Module Routeur F1ATB local (v0.3.30) : visible seulement
    // si un routeur est ajouté dans Appareils.
    ROUTER("Routeur", Icons.Filled.WaterDrop),
    BILAN("Bilan", Icons.Filled.BarChart),
    DEVICES("Appareils", Icons.Filled.Devices),
}

@Composable
fun App(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    // L'écran de chargement EST l'interface affichée : le marqueur part
    // dès la première composition, pas à la fin du chargement — sinon
    // fermer l'application pendant un chargement lent passait pour un
    // crash au lancement suivant (v0.3.62).
    LaunchedEffect(Unit) {
        CrashGuard.step(context, "premiere_composition")
        CrashGuard.step(context, CrashGuard.STEP_INTERFACE)
    }
    LaunchedEffect(state.phase) {
        if (state.phase != AppPhase.LOADING) {
            CrashGuard.step(context, "chargement_termine")
        }
    }
    var showGuide by remember { mutableStateOf(false) }
    var wallActive by remember { mutableStateOf(false) }
    BackHandler(enabled = showGuide) { showGuide = false }
    // Mise à jour testeurs (v0.3.20, builds debug uniquement) :
    // contrôle automatique silencieux au lancement et à chaque
    // retour au premier plan, au plus une fois toutes les 5 minutes ;
    // inerte en release Play Store.
    val updateManager = remember {
        fr.sos82.isycloudbuddy.update.UpdateManager(context)
    }
    LaunchedEffect(updateManager) {
        // Lancement à froid : contrôle toujours lancé (si activé),
        // l'intervalle ne masque jamais un dépôt fait app fermée.
        updateManager.checkAutomatically(
            trigger = "lancement à froid", coldLaunch = true,
        )
    }
    // Relecture locale quasi-live uniquement au premier plan.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm, updateManager) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    vm.setForeground(true)
                    // Retour au premier plan : découverte d'une
                    // version déposée entre-temps (bornée à
                    // échéance reprogrammée, voir UpdateLogic).
                    updateManager.setForeground(true)
                }
                Lifecycle.Event.ON_STOP -> {
                    vm.setForeground(false)
                    updateManager.setForeground(false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Style verre partout (v0.3.75-dev) : fourni à la racine,
    // fond dégradé profond derrière tous les écrans. Éteint
    // par défaut : fond et rendu actuels inchangés. Le mode
    // mural garde son rendu propre, verre coupé dedans.
    val glassStyle = state.settings.glassStyle && !wallActive
    CompositionLocalProvider(
        LocalGlassStyle provides glassStyle,
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (glassStyle) Color.Transparent
                else IsyColors.Background,
            )
            // Insets système (v0.3.61-dev) : bord-à-bord forcé
            // (Android 15), le titre et les icônes se mélangeaient
            // à la barre de statut chez certains testeurs, et
            // l'engrenage devenait inaccessible en paysage.
            // safeDrawing partout, sauf mode mural plein écran voulu.
            .then(
                if (wallActive) Modifier
                else Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
            )
    ) {
        if (glassStyle) GlassBackground()
        when {
            showGuide -> GuideScreen(
                onBack = { showGuide = false },
                updateManager = updateManager,
                expertMode = state.settings.expertMode,
            )
            state.phase == AppPhase.LOADING -> LoadingScreen(state.startupError)
            state.phase == AppPhase.TERMS -> TermsScreen(
                onAccept = { vm.acceptTerms() },
                onOpenGuide = { showGuide = true },
            )
            state.phase == AppPhase.LOGIN -> LoginScreen(
                vm = vm,
                busy = state.busy,
                errorMessage = state.errorMessage,
                onOpenGuide = { showGuide = true },
            )
            else -> MainScaffold(
                vm = vm,
                onOpenGuide = { showGuide = true },
                updateManager = updateManager,
                onWallActiveChange = { wallActive = it },
            )
        }
    }
    }
}

@Composable
private fun LoadingScreen(startupError: String? = null) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (startupError == null) {
            CircularProgressIndicator(color = IsyColors.Accent)
            Spacer(Modifier.height(16.dp))
            Text(
                "Chargement de votre installation…",
                style = MaterialTheme.typography.bodyLarge,
                color = IsyColors.TextSecondary,
            )
        } else {
            Text(
                startupError,
                style = MaterialTheme.typography.bodyLarge,
                color = IsyColors.Error,
            )
        }
    }
}

@Composable
private fun MainScaffold(
    vm: MainViewModel,
    onOpenGuide: () -> Unit,
    updateManager: fr.sos82.isycloudbuddy.update.UpdateManager,
    onWallActiveChange: (Boolean) -> Unit = {},
) {
    val state by vm.state.collectAsState()
    var showSettings by remember { mutableStateOf(false) }
    var settingsInitialSection by remember {
        mutableStateOf<fr.sos82.isycloudbuddy.domain.SettingsSection?>(null)
    }
    // v0.3.11 : l'engrenage ouvre ET ferme les Réglages, le retour
    // système les ferme aussi, sans remonter en haut de la page.
    BackHandler(enabled = showSettings) { showSettings = false }
    var showWall by remember { mutableStateOf(false) }
    LaunchedEffect(showWall) { onWallActiveChange(showWall) }
    var showHeroEditor by remember { mutableStateOf(false) }
    BackHandler(enabled = showHeroEditor) { showHeroEditor = false }
    // Photo de maison locale (v0.3.13), rechargée à chaque import.
    val context = LocalContext.current
    val heroPhoto = remember(state.heroCustom.photoVersion) {
        if (state.heroCustom.hasPhoto) {
            fr.sos82.isycloudbuddy.data.HeroPhoto.load(context)
                ?.asImageBitmap()
        } else {
            null
        }
    }
    // Pastille discrète de mise à jour testeurs dans le titre
    // (v0.3.22) : dernier contrôle connu, persisté. Inerte en
    // release Play (le manager ne la lève jamais).
    val updateBadge by updateManager.titleBadge.collectAsState()
    val updateKnownVersion by updateManager.knownVersion
        .collectAsState()
    val presence = fr.sos82.isycloudbuddy.domain
        .InstallationPresence.of(state.station)
    val hasEvse = presence.hasEvse
    val hasRouter = state.f1atbConfigs.any { it.enabled }
    // V0.3.26 : modules parcourables au glissement
    // horizontal, même ordre et même filtrage que la barre
    // du bas (module absent = ni onglet ni page vide).
    val visibleTabs = fr.sos82.isycloudbuddy.domain
        .visibleModuleNames(presence.hasBattery, hasEvse, hasRouter)
        .mapNotNull { name ->
            Tab.entries.firstOrNull { it.name == name }
        }
    val pagerState = rememberPagerState(
        pageCount = { visibleTabs.size },
    )
    // v0.3.55-dev : le pager est l'unique source de vérité.
    // Avant, deux effets se contredisaient pendant
    // l'animation d'un clic barre du bas : la page
    // intermédiaire traversée réécrivait l'onglet actif,
    // ce qui annulait l'animation en cours et laissait la
    // page calée entre deux modules. Désormais l'onglet
    // affiché est dérivé de la page du pager, et un clic
    // lance directement l'animation vers sa cible ; un
    // clic rapide suivant annule la précédente et repart
    // de la position courante vers la nouvelle cible.
    val tab = visibleTabs.getOrElse(pagerState.currentPage) {
        Tab.HOME
    }
    val navScope = rememberCoroutineScope()
    var navJob by remember {
        mutableStateOf<kotlinx.coroutines.Job?>(null)
    }
    fun navigateTo(target: Tab) {
        val index = visibleTabs.indexOf(target)
        if (index < 0) return
        navJob?.cancel()
        navJob = navScope.launch {
            pagerState.animateScrollToPage(index)
        }
    }
    // Navigation demandée hors pager (mode mural) : appliquée
    // dès que le pager est de nouveau composé, page calée
    // exactement sur le module demandé.
    var pendingTab by remember { mutableStateOf<Tab?>(null) }
    LaunchedEffect(pendingTab, visibleTabs) {
        val target = pendingTab ?: return@LaunchedEffect
        val index = visibleTabs.indexOf(target)
        if (index >= 0) {
            pagerState.scrollToPage(index)
        }
        pendingTab = null
    }
    // Module disparu (changement de centrale) : retour Accueil.
    // Règle v0.3.15 : un appareil absent n'a ni onglet ni mention.
    LaunchedEffect(hasEvse, presence.hasBattery, hasRouter) {
        if ((!hasEvse && tab == Tab.EVSE) ||
            (!hasRouter && tab == Tab.ROUTER) ||
            (!presence.hasBattery && tab == Tab.BATTERIES)
        ) {
            pendingTab = Tab.HOME
        }
    }
    var wallNightDim by remember { mutableStateOf(true) }
    val station = state.station

    if (showWall && station != null) {
        WallScreen(
            station = station,
            tariff = state.tariff,
            tempoColors = state.tempoColors,
            nightDim = wallNightDim,
            onExit = { showWall = false },
            liveActivating = state.liveActivating,
            liveActive = state.liveActive,
            liveRemainingSec = state.liveRemainingSec,
            onToggleLive = { vm.toggleLiveMode() },
            forecast = state.forecast,
            forecastSettings = state.forecastSettings,
            demo = state.demo,
            heroCustom = state.heroCustom,
            heroPhoto = heroPhoto,
            custom = state.wallCustom,
            onNavigate = { target ->
                showWall = false
                pendingTab = when (target) {
                    HeroTarget.PRODUCTION -> Tab.PRODUCTION
                    HeroTarget.BILAN -> Tab.BILAN
                    HeroTarget.BATTERIES -> Tab.BATTERIES
                    HeroTarget.DEVICES -> Tab.DEVICES
                    HeroTarget.EVSE -> Tab.EVSE
                }
            },
        )
        return
    }
    // Contenu principal, composé sous les bandeaux translucides :
    // chaque écran tient compte de LocalBarInsets dans ses marges
    // de défilement (v0.3.71-dev).
    @Composable
    fun MainContent() {
        Box(modifier = Modifier.fillMaxSize()) {
                if (showHeroEditor && station != null) {
                    HeroPlacementEditor(
                        vm = vm,
                        station = station,
                        custom = state.heroCustom,
                        photo = heroPhoto,
                        onClose = { showHeroEditor = false },
                        panelSettings = state.forecastSettings,
                    )
                } else if (showSettings) {
                    SettingsScreen(
                        vm = vm,
                        currentTabLabel = tab.label,
                        onOpenGuide = onOpenGuide,
                        onClose = { showSettings = false },
                        initialSection = settingsInitialSection,
                        wallNightDim = wallNightDim,
                        onWallNightDimChange = { wallNightDim = it },
                        onOpenWall = {
                            showSettings = false
                            showWall = true
                        },
                        onOpenHeroEditor = {
                            showSettings = false
                            showHeroEditor = true
                        },
                    )
                } else if (station == null) {
                    val barInsets = LocalBarInsets.current
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                                top = 16.dp + barInsets.top,
                                bottom = 16.dp + barInsets.bottom,
                            ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        BentoCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Aucune centrale n'a été remontée par le cloud Isypower " +
                                    "pour ce compte. Vérifiez que votre installation y est " +
                                    "bien enregistrée, puis actualisez.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = IsyColors.TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            AccentButton(
                                text = "Actualiser",
                                onClick = { vm.refresh() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            GhostButton(
                                text = "Se déconnecter",
                                onClick = { vm.logout() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                } else {
                    // V0.3.26 : glissement horizontal entre modules,
                    // dans les deux sens. Les gestes existants
                    // gardent la main sur leur zone : défilement
                    // vertical des pages, chips horizontales,
                    // curseurs des graphiques. Aucune page voisine
                    // composée à l'avance (beyondViewport = 0).
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 0,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                    when (visibleTabs.getOrElse(page) { Tab.HOME }) {
                        Tab.HOME -> DashboardScreen(
                            station = station,
                            fetchedAtMs = state.snapshot?.fetchedAtMs ?: 0L,
                            fromCache = state.fromCache,
                            demo = state.demo,
                            history = state.history,
                            socLowPercent = state.settings.socLowPercent,
                            socHighPercent = state.settings.socHighPercent,
                            tariff = state.tariff,
                            tempoColors = state.tempoColors,
                            onOpenWall = { showWall = true },
                            liveActivating = state.liveActivating,
                            liveActive = state.liveActive,
                            liveRemainingSec = state.liveRemainingSec,
                            onToggleLive = { vm.toggleLiveMode() },
                            forecast = state.forecast,
                            forecastSettings = state.forecastSettings,
                            expert = state.settings.expertMode,
                            standalone = state.standalone,
                            hasSources = state.pvSources.isNotEmpty() ||
                                state.meterSources.isNotEmpty() ||
                                state.titanConfigs.isNotEmpty(),
                            heroCustom = state.heroCustom,
                            heroPhoto = heroPhoto,
                            onExpertChange = { vm.setExpertMode(it) },
                            dayCurveHidden = vm.statsSelection()
                                .filter { it.startsWith("daycurve:") }
                                .toSet(),
                            onToggleDayCurve = {
                                vm.toggleStatsSelection(it)
                            },
                            dayCurveSource =
                                state.settings.dayCurveSource,
                            dayCurveCloudAvailable =
                                !state.demo && !state.standalone,
                            dayCurveCloudEntry = state.pastCloudCurves[
                                java.time.LocalDate.now().toString()
                            ],
                            dayCurveCloudLoading =
                                state.pastCloudCurveLoading ==
                                    java.time.LocalDate.now()
                                        .toString(),
                            dayCurveExternalLabels = buildList {
                                state.pvSources
                                    .filter { it.enabled }
                                    .forEach { add(it.label) }
                                state.meterSources
                                    .filter { it.enabled }
                                    .forEach { add(it.label) }
                                state.titanConfigs
                                    .filter { it.enabled }
                                    .forEach {
                                        add(it.label + " (local)")
                                    }
                            },
                            refreshMinutes = state.refreshMinutes,
                            cloudRateLimitNote = state.cloudRateLimitNote,
                            smartMeter = state.smartMeter,
                            titanData = state.titanData,
                            onDayCurveSourceChange = {
                                vm.setDayCurveSource(it)
                            },
                            onLoadDayCurveCloud = {
                                vm.loadPastCloudCurve(
                                    station.stationId,
                                    java.time.LocalDate.now(),
                                )
                            },
                            onRetryDayCurveCloud = {
                                vm.loadPastCloudCurve(
                                    station.stationId,
                                    java.time.LocalDate.now(),
                                    force = true,
                                )
                            },
                            onNavigate = { target ->
                                navigateTo(when (target) {
                                    HeroTarget.PRODUCTION -> Tab.PRODUCTION
                                    HeroTarget.BILAN -> Tab.BILAN
                                    HeroTarget.BATTERIES -> Tab.BATTERIES
                                    HeroTarget.DEVICES -> Tab.DEVICES
                                    HeroTarget.EVSE -> Tab.EVSE
                                })
                            },
                        )
                        Tab.PRODUCTION -> ProductionScreen(
                            station = station,
                            forecast = state.forecast,
                            forecastSettings = state.forecastSettings,
                            history = state.history,
                            demo = state.demo,
                            standalone = state.standalone,
                            pvConnectors = state.snapshot?.pvConnectors.orEmpty(),
                            onOpenPanelSetup = {
                                settingsInitialSection =
                                    fr.sos82.isycloudbuddy.domain
                                        .SettingsSection.FORECAST
                                showSettings = true
                            },
                            expert = state.settings.expertMode,
                            pvSamples = state.pvSamples,
                            pvSources = state.pvSources,
                            isypowerFetchedAtMs = state.snapshot?.fetchedAtMs ?: 0L,
                            refreshMinutes = state.refreshMinutes,
                            nowMs = state.nowMs,
                            pastCloudCurves = state.pastCloudCurves,
                            pastCloudCurveLoading = state.pastCloudCurveLoading,
                            pastCloudCurveLoadingSinceMs =
                                state.pastCloudCurveLoadingSinceMs,
                            onLoadPastCloudCurve = { id, date ->
                                vm.loadPastCloudCurve(id, date)
                            },
                            onRetryPastCloudCurve = { id, date ->
                                vm.loadPastCloudCurve(
                                    id, date, force = true,
                                )
                            },
                        )
                        Tab.BATTERIES -> BatteriesScreen(
                            vm = vm,
                            station = station,
                            busy = state.sendingControl,
                            refreshing = state.refreshing,
                            demo = state.demo,
                            standalone = state.standalone,
                            expert = state.settings.expertMode,
                            tariff = state.tariff,
                            onControl = { label, realAction, demoTransform ->
                                vm.performControl(label, realAction, demoTransform)
                            },
                        )
                        Tab.BILAN -> BilanScreen(
                            f1atbData = state.f1atbData,
                            station = station,
                            tariff = state.tariff,
                            tempoColors = state.tempoColors,
                            history = state.history,
                            demo = state.demo,
                            expert = state.settings.expertMode,
                            standalone = state.standalone,
                            pvSamples = state.pvSamples,
                            pvSources = state.pvSources,
                            pastShellyDays = state.pastShellyDays,
                            pastShellyLoading = state.pastShellyLoading,
                            onLoadPastShellyDay = { vm.loadPastShellyDay(it) },
                            pastCloudPeriods = state.pastCloudPeriods,
                            pastCloudLoading = state.pastCloudLoading,
                            pastCloudLoadingSinceMs =
                                state.pastCloudLoadingSinceMs,
                            pastCloudCurveLoading =
                                state.pastCloudCurveLoading,
                            pastCloudCurveLoadingSinceMs =
                                state.pastCloudCurveLoadingSinceMs,
                            onLoadPastCloudPeriod = { id, period, anchor ->
                                vm.loadPastCloudPeriod(id, period, anchor)
                            },
                            cloudKey = { id, period, anchor ->
                                vm.pastCloudKey(id, period, anchor)
                            },
                            statsSelection = vm.statsSelection(),
                            onToggleStatsSelection = {
                                vm.toggleStatsSelection(it)
                            },
                            meterSources = state.meterSources,
                            meterData = state.meterData,
                            gridChoice = state.gridMeterChoice,
                            pastDeviceStats = state.pastDeviceStats,
                            pastDeviceStatsLoading =
                                state.pastDeviceStatsLoading,
                            onLoadDeviceStats = { id, date ->
                                vm.loadPastDeviceStats(id, date)
                            },
                            pastMeterDays = state.pastMeterDays,
                            onLoadMeterDays = { vm.loadPastMeterDays(it) },
                            pastCloudCurves = state.pastCloudCurves,
                            onLoadPastCloudCurve = { id, date ->
                                vm.loadPastCloudCurve(id, date)
                            },
                            onRetryPastCloud = { id, period, anchor ->
                                vm.loadPastCloudPeriod(
                                    id, period, anchor, force = true,
                                )
                                if (period ==
                                    fr.sos82.isycloudbuddy.domain
                                        .Period.DAY
                                ) {
                                    vm.loadPastCloudCurve(
                                        id, anchor, force = true,
                                    )
                                }
                            },
                        )
                        Tab.EVSE -> EvseScreen(
                            vm = vm,
                            station = station,
                            busy = state.sendingControl,
                            demo = state.demo,
                            tariff = state.tariff,
                            tempoColors = state.tempoColors,
                            history = state.history,
                            expert = state.settings.expertMode,
                            onControl = { label, realAction, demoTransform ->
                                vm.performControl(label, realAction, demoTransform)
                            },
                        )
                        Tab.ROUTER -> RouterScreen(
                            vm = vm,
                            expert = state.settings.expertMode,
                        )
                        Tab.DEVICES -> DevicesScreen(
                            vm = vm,
                            station = station,
                            pvConnectors = state.snapshot?.pvConnectors.orEmpty(),
                            busy = state.sendingControl,
                            onControl = { label, realAction, demoTransform ->
                                vm.performControl(label, realAction, demoTransform)
                            },
                            onRename = { key, alias -> vm.rename(key, alias) },
                            onOpenEvse = { navigateTo(Tab.EVSE) },
                            onOpenRouter = { navigateTo(Tab.ROUTER) },
                            onOpenGuide = onOpenGuide,
                        )
                    }
                    }
                }
            }
        }


    // Bandeaux en surimpression (v0.3.71-dev, option
    // v0.3.72 éteinte par défaut) : translucides seulement
    // si l'utilisateur active l'option, opaques sinon. Les
    // écrans ajoutent les hauteurs mesurées à leurs marges
    // de défilement pour que rien ne soit coupé au repos.
    // Les insets système restent gérés à la racine
    // (safeDrawing, v0.3.61-dev), inchangés.
    var topBarHeight by remember { mutableStateOf(66.dp) }
    var bottomBarHeight by remember { mutableStateOf(80.dp) }
    val barDensity = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (LocalGlassStyle.current) {
                    Color.Transparent
                } else {
                    IsyColors.Background
                },
            ),
    ) {
        // Contenu d'abord, bandeaux par-dessus.
        CompositionLocalProvider(
            LocalBarInsets provides BarInsets(
                top = topBarHeight,
                bottom = bottomBarHeight,
            ),
        ) {
            MainContent()
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    topBarHeight = with(barDensity) {
                        size.height.toDp()
                    }
                }
                .then(
                    if (LocalGlassStyle.current) {
                        // Bandeau haut verre : dégradé profond,
                        // translucide seulement si l'option
                        // « Bandeaux translucides » est activée,
                        // opaque sinon (v0.3.81-dev).
                        Modifier.background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF0E2A4A).copy(
                                        alpha = fr.sos82
                                            .isycloudbuddy.domain
                                            .glassTopBarAlpha(
                                                state.settings
                                                    .translucentBars,
                                                fr.sos82
                                                    .isycloudbuddy
                                                    .domain
                                                    .GLASS_TOP_BAR_TOP_ALPHA,
                                            ),
                                    ),
                                    Color(0xFF0A1E38).copy(
                                        alpha = fr.sos82
                                            .isycloudbuddy.domain
                                            .glassTopBarAlpha(
                                                state.settings
                                                    .translucentBars,
                                                fr.sos82
                                                    .isycloudbuddy
                                                    .domain
                                                    .GLASS_TOP_BAR_BOTTOM_ALPHA,
                                            ),
                                    ),
                                ),
                            ),
                        )
                    } else {
                        Modifier.background(
                            topBarColor(
                                state.settings.translucentBars,
                            ),
                        )
                    },
                )
                .padding(start = PAGE_SIDE_MARGIN_DP, end = 8.dp, top = 14.dp, bottom = 4.dp)
        ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            // v0.3.22 : toucher le titre quand la
                            // pastille est là ouvre le Guide sur
                            // la carte Mises à jour testeurs.
                            // Zone tactile = tout le bloc titre,
                            // bien plus grande que la pastille.
                            .then(
                                if (updateBadge !=
                                    fr.sos82.isycloudbuddy.update
                                        .UpdateLogic.TitleBadge.NONE
                                ) {
                                    Modifier
                                        .semantics {
                                            role = Role.Button
                                            contentDescription =
                                                if (updateBadge ==
                                                    fr.sos82
                                                        .isycloudbuddy
                                                        .update.UpdateLogic
                                                        .TitleBadge
                                                        .READY_TO_INSTALL
                                                ) {
                                                    "Mise à jour " +
                                                        "$updateKnownVersion " +
                                                        "prête à installer, " +
                                                        "ouvrir les mises " +
                                                        "à jour testeurs"
                                                } else {
                                                    "Mise à jour " +
                                                        "$updateKnownVersion " +
                                                        "disponible, ouvrir " +
                                                        "les mises à jour " +
                                                        "testeurs"
                                                }
                                        }
                                        .clickable { onOpenGuide() }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        // v0.3.21 : version installée à côté du
                        // titre, en haut à gauche (demande
                        // utilisateur), lue dans BuildConfig.
                        // v0.3.22 : pastille discrète accolée à
                        // la version si une mise à jour testeurs
                        // est connue — cyan : à télécharger,
                        // verte : prête à installer. Aucun
                        // texte, aucun clignotement.
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                "IsyCloudBuddy",
                                // 17,5 sp : titre (~131 dp) +
                                // 6 + version (~38) + 4 +
                                // pastille 8 = ~187 dp ≤ 192 dp
                                // disponibles à 360 dp, icônes
                                // comprises (rendu de contrôle
                                // PIL v0.3.22).
                                style = MaterialTheme.typography
                                    .titleLarge
                                    .copy(fontSize = 17.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = IsyColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = IsyColors.Accent,
                                maxLines = 1,
                            )
                            if (updateBadge !=
                                fr.sos82.isycloudbuddy.update
                                    .UpdateLogic.TitleBadge.NONE
                            ) {
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .padding(bottom = 3.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (updateBadge ==
                                                fr.sos82.isycloudbuddy
                                                    .update.UpdateLogic
                                                    .TitleBadge
                                                    .READY_TO_INSTALL
                                            ) {
                                                IsyColors.AccentGreen
                                            } else {
                                                IsyColors.Accent
                                            },
                                        ),
                                )
                            }
                        }
                        Text(
                            station?.name ?: "Aucune centrale",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.refreshing || state.busy) {
                        CircularProgressIndicator(
                            color = IsyColors.Accent,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Actualiser",
                            tint = IsyColors.Accent,
                        )
                    }
                    IconButton(onClick = onOpenGuide) {
                        Icon(
                            Icons.Filled.HelpOutline,
                            contentDescription = "Guide",
                            tint = IsyColors.Accent,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (!showSettings) {
                                settingsInitialSection = null
                            }
                            showSettings = !showSettings
                        },
                        enabled = true,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            if (showSettings) {
                                Icons.Filled.Close
                            } else {
                                Icons.Filled.Settings
                            },
                            contentDescription = if (showSettings) {
                                "Fermer les réglages"
                            } else {
                                "Réglages"
                            },
                            tint = IsyColors.Accent,
                        )
                    }
                }
                val stations = state.snapshot?.stations ?: emptyList()
                if (stations.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        stations.forEach { candidate ->
                            FilterChip(
                                selected = station?.stationId == candidate.stationId,
                                onClick = { vm.selectStation(candidate.stationId) },
                                label = { ButtonLabel(candidate.name, compact = true) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = IsyColors.Accent,
                                    selectedLabelColor = IsyColors.Background,
                                    containerColor = IsyColors.Surface,
                                    labelColor = IsyColors.TextSecondary,
                                ),
                            )
                        }
                    }
                }
                if (state.liveActive) {
                    // Live synchronisé : âge de chaque source visible,
                    // aucune valeur ancienne mélangée sans signalement.
                    Spacer(Modifier.height(6.dp))
                    Column {
                        Text(
                            "Live ${state.liveRemainingSec} s · âges des relevés",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = IsyColors.Accent,
                        )
                        FreshnessText(
                            fetchedAtMs = state.snapshot?.fetchedAtMs ?: 0L,
                            nowMs = state.nowMs,
                            expectedMs = 6_000L,
                            cadenceLabel = "Isypower live ~6 s",
                        )
                        state.pvData.forEach { data ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    data.label + " : ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IsyColors.TextSecondary,
                                )
                                val sourceConfig = state.pvSources
                                    .firstOrNull {
                                        it.sourceId == data.sourceId
                                    }
                                FreshnessText(
                                    fetchedAtMs = data.fetchedAtMs,
                                    nowMs = state.nowMs,
                                    expectedMs = sourceConfig?.let {
                                        PvCadence.intervalMs(it)
                                    } ?: PvCadence.intervalMs(data.kind)
                                        ?: 300_000L,
                                    cadenceLabel = sourceConfig?.let {
                                        PvCadence.label(it)
                                    } ?: PvCadence.label(data.kind),
                                )
                            }
                        }
                    }
                }
                state.errorMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    MessageBanner(message, IsyColors.Error) { vm.clearMessages() }
                }
                state.infoMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    MessageBanner(message, IsyColors.AccentGreen) { vm.clearMessages() }
                }
                UpdateBanner(updateManager, state.settings.expertMode)
            // Filet discret : sépare le bandeau du contenu
            // qui défile dessous, sans le rigidifier.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(TopBarDividerColor),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    bottomBarHeight = with(barDensity) {
                        size.height.toDp()
                    }
                },
        ) {
            val floatingBar = state.settings.floatingBar
            if (!floatingBar) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(BottomBarDividerColor),
                )
            }
            // Barre flottante verre (v0.3.75-dev, option
            // séparée éteinte par défaut) : décollée des bords,
            // bordure lumineuse, halo cyan SOS82, translucide
            // seulement si « Bandeaux translucides » est
            // activé, opaque sinon (v0.3.81-dev),
            // libellés conservés. La hauteur mesurée inclut
            // les marges : rien n'est coupé au repos, insets
            // système inchangés à la racine.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (floatingBar) 14.dp else 0.dp,
                        end = if (floatingBar) 14.dp else 0.dp,
                        bottom = if (floatingBar) 12.dp else 0.dp,
                    ),
            ) {
            NavigationBar(
                modifier = if (floatingBar) {
                    Modifier
                        .shadow(
                            elevation = 18.dp,
                            shape = RoundedCornerShape(28.dp),
                            ambientColor = IsyColors.Accent
                                .copy(alpha = 0.35f),
                            spotColor = IsyColors.Accent
                                .copy(alpha = 0.35f),
                        )
                        .clip(RoundedCornerShape(28.dp))
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White
                                        .copy(alpha = 0.45f),
                                    IsyColors.Accent
                                        .copy(alpha = 0.35f),
                                ),
                            ),
                            shape = RoundedCornerShape(28.dp),
                        )
                } else {
                    Modifier
                },
                containerColor = if (floatingBar) {
                    // Même option que les bandeaux
                    // (v0.3.81-dev) : opaque si « Bandeaux
                    // translucides » est éteint, translucide
                    // s'il est allumé.
                    floatingBarColor(
                        state.settings.translucentBars,
                    )
                } else {
                    bottomBarColor(
                        state.settings.translucentBars,
                    )
                },
                tonalElevation = 0.dp,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                // Libellés entiers sur une ligne, même à 7 modules
                // et 360 dp (v0.3.51-dev : « Productio » tronqué) :
                // taille réduite quand Borne et Routeur s'ajoutent.
                val navLabelSize = when {
                    visibleTabs.size >= 7 -> 8.5.sp
                    visibleTabs.size == 6 -> 10.sp
                    else -> 11.sp
                }
                visibleTabs.forEach { candidate ->
                    NavigationBarItem(
                        selected = tab == candidate,
                        onClick = { navigateTo(candidate); showSettings = false },
                        icon = {
                            Icon(candidate.icon, contentDescription = candidate.label)
                        },
                        label = {
                            Text(
                                candidate.label,
                                style = MaterialTheme.typography.labelSmall
                                    .copy(
                                        fontSize = navLabelSize,
                                        letterSpacing = 0.sp,
                                    ),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = IsyColors.Accent,
                            selectedTextColor = IsyColors.Accent,
                            unselectedIconColor = IsyColors.TextSecondary,
                            unselectedTextColor = IsyColors.TextSecondary,
                            indicatorColor = if (floatingBar) {
                                IsyColors.Accent
                                    .copy(alpha = 0.22f)
                            } else {
                                IsyColors.SurfaceElevated
                            },
                        ),
                    )
                }
            }
            }
        }
    }
}


@Composable
private fun MessageBanner(message: String, color: androidx.compose.ui.graphics.Color, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Fermer", tint = color)
        }
    }
}

@Composable
private fun TermsScreen(onAccept: () -> Unit, onOpenGuide: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PAGE_SIDE_MARGIN_DP, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            "Bienvenue dans IsyCloudBuddy",
            style = MaterialTheme.typography.headlineMedium,
            color = IsyColors.TextPrimary,
        )
        Text(
            "Application indépendante de suivi de votre installation " +
                "solaire, sans serveur intermédiaire : avec votre compte " +
                "Isypower Cloud (Materfrance), ou sans compte, avec vos " +
                "seuls équipements connectés (Deye, Hoymiles, Shelly, " +
                "Titan en local…).",
            style = MaterialTheme.typography.bodyLarge,
            color = IsyColors.TextSecondary,
        )
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Conditions d'utilisation",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "• IsyCloudBuddy est un projet communautaire indépendant, sans lien " +
                    "avec Materfrance ni Isypower.\n" +
                    "• Vos identifiants sont saisis uniquement dans l'application et " +
                    "stockés chiffrés sur votre téléphone (Android Keystore). Ils ne " +
                    "sont transmis qu'au service concerné pour la connexion.\n" +
                    "• Les contrôles (batterie, compteur, borne) envoient de vraies " +
                    "commandes à votre installation, toujours après votre confirmation " +
                    "explicite. Vous restez responsable des réglages appliqués.\n" +
                    "• Les données proviennent du cloud, actualisées environ toutes " +
                    "les 3 minutes : elles peuvent être retardées ou indisponibles.\n" +
                    "• Logiciel fourni « en l'état », sans garantie, sous licence MIT.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        AccentButton(
            text = "J'accepte et je continue",
            onClick = onAccept,
            modifier = Modifier.fillMaxWidth(),
        )
        GhostButton(
            text = "Lire le guide d'abord",
            onClick = onOpenGuide,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LoginScreen(
    vm: MainViewModel,
    busy: Boolean,
    errorMessage: String?,
    onOpenGuide: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PAGE_SIDE_MARGIN_DP, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Text(
            "IsyCloudBuddy",
            style = MaterialTheme.typography.displayMedium,
            color = IsyColors.TextPrimary,
        )
        Text(
            "Connectez-vous avec votre compte Isypower Cloud, ou " +
                "utilisez l'application sans compte avec vos seuls " +
                "équipements connectés (Deye, Hoymiles OpenDTU, " +
                "compteur Shelly ou Solarman, Titan en local). Vos " +
                "identifiants restent chiffrés sur votre téléphone.",
            style = MaterialTheme.typography.bodyLarge,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Nom d'utilisateur Isypower") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = textFieldColors(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Mot de passe") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
            colors = textFieldColors(),
        )
        if (errorMessage != null) {
            MessageBanner(errorMessage, IsyColors.Error) { vm.clearMessages() }
            GhostButton(
                text = if (copied) "Diagnostic copié" else "Copier le diagnostic",
                compact = true,
                onClick = {
                    clipboard.setText(
                        AnnotatedString(vm.diagnosticText("Connexion", BuildConfig.VERSION_NAME))
                    )
                    copied = true
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Le diagnostic ne contient ni identifiant, ni mot de passe, ni jeton, " +
                    "ni numéro de série : uniquement la version, l'écran et le code d'erreur.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        AccentButton(
            text = if (busy) "Connexion en cours…" else "Se connecter à Isypower",
            onClick = { vm.login(username, password) },
            enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
        AccentButton(
            text = "Utiliser sans compte Isypower",
            onClick = { vm.enterStandalone() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Sans compte : production, réseau, maison et batteries " +
                "viennent de vos équipements connectés. Pas de borne " +
                "ni de contrôles cloud. Vous pourrez ajouter un " +
                "compte Isypower plus tard sans rien perdre.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        GhostButton(
            text = "Découvrir en mode démo",
            onClick = { vm.enterDemo() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        GhostButton(
            text = "Guide et à propos",
            onClick = onOpenGuide,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = IsyColors.Accent,
    unfocusedBorderColor = IsyColors.Border,
    focusedLabelColor = IsyColors.Accent,
    unfocusedLabelColor = IsyColors.TextSecondary,
    focusedTextColor = IsyColors.TextPrimary,
    unfocusedTextColor = IsyColors.TextPrimary,
    cursorColor = IsyColors.Accent,
)

@Composable
private fun SettingsScreen(
    vm: MainViewModel,
    currentTabLabel: String,
    onOpenGuide: () -> Unit,
    onClose: () -> Unit,
    wallNightDim: Boolean = true,
    onWallNightDimChange: (Boolean) -> Unit = {},
    onOpenWall: () -> Unit = {},
    onOpenHeroEditor: () -> Unit = {},
    initialSection: fr.sos82.isycloudbuddy.domain.SettingsSection? = null,
) {
    val state by vm.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var purchasePrice by remember(state.settings.purchasePriceEurKwh) {
        mutableStateOf(state.settings.purchasePriceEurKwh?.toString()?.replace('.', ',') ?: "")
    }
    var feedInPrice by remember(state.settings.feedInPriceEurKwh) {
        mutableStateOf(state.settings.feedInPriceEurKwh?.toString()?.replace('.', ',') ?: "")
    }
    var socLow by remember(state.settings.socLowPercent) {
        mutableStateOf(state.settings.socLowPercent.toString())
    }
    var socHigh by remember(state.settings.socHighPercent) {
        mutableStateOf(state.settings.socHighPercent.toString())
    }
    var settingsSaved by remember { mutableStateOf(false) }
    // Index 1 écran + sous-pages (v0.3.70-dev) : aucun
    // réglage supprimé, seuils SOC dans Notifications.
    var section by remember(initialSection) {
        mutableStateOf(initialSection)
    }
    var settingsQuery by remember { mutableStateOf("") }
    BackHandler(enabled = section != null) { section = null }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                top = 12.dp + barInsets.top,
            ),
    ) {
        // En-tête fixe : index ou sous-page, retour et
        // fermeture toujours accessibles (v0.3.70-dev).
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (section != null) {
                IconButton(onClick = { section = null }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Retour aux réglages",
                        tint = IsyColors.Accent,
                    )
                }
            }
            Text(
                section?.title ?: "Réglages",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GhostButton(text = "Fermer", compact = true, onClick = onClose)
        }
        Spacer(Modifier.height(10.dp))
        if (section == null) {
            OutlinedTextField(
                value = settingsQuery,
                onValueChange = { settingsQuery = it },
                label = { Text("Rechercher un réglage") },
                placeholder = { Text("Tempo, mural, abonnement…") },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = IsyColors.TextSecondary,
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors(),
            )
            Spacer(Modifier.height(10.dp))
            val visibleSections =
                fr.sos82.isycloudbuddy.domain
                    .searchSettingsSections(settingsQuery)
            if (visibleSections.isEmpty()) {
                Text(
                    "Aucun réglage ne correspond à votre recherche.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp + barInsets.bottom),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleSections.forEach { entry ->
                    val summary = when (entry) {
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.ACCOUNT_SOURCES -> when {
                            state.demo -> "Mode démo"
                            state.standalone -> "Sans compte Isypower"
                            else -> "Connecté"
                        } + " · " + (
                            state.pvSources.size +
                                state.meterSources.size +
                                state.titanConfigs.size +
                                state.f1atbConfigs.size
                            ) + " sources locales"
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.TARIFF ->
                            state.tariff.contract.label +
                                (state.tariff.hcRanges.firstOrNull()
                                    ?.let {
                                        " · HC " + it.label()
                                            .replace(" h 00", " h")
                                    }
                                    ?: "") +
                                if (state.tariff
                                        .subscriptionMonthlyEur > 0
                                ) {
                                    " · abo."
                                } else {
                                    ""
                                }
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.DISPLAY_WALL ->
                            (if (state.settings.expertMode) {
                                "Expert"
                            } else {
                                "Simple"
                            }) + " · mural " +
                                if (state.wallCustom.sober) {
                                    "sobre"
                                } else {
                                    "normal"
                                }
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.HOUSE ->
                            if (state.heroCustom.hasPhoto) {
                                "Photo personnalisée"
                            } else {
                                "Illustration par défaut"
                            }
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.FORECAST ->
                            state.forecastSettings.placeLabel
                                ?: "Non configurée"
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.NOTIFICATIONS ->
                            (if (state.notificationSettings.enabled) {
                                "Activées"
                            } else {
                                "Désactivées"
                            }) + " · SOC " +
                                state.settings.socLowPercent + "–" +
                                state.settings.socHighPercent + " %"
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.REFRESH_DATA ->
                            "Cloud toutes les " +
                                state.refreshMinutes + " min"
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.GUIDE ->
                            "IsyCloudBuddy " + BuildConfig.VERSION_NAME
                    }
                    val icon = when (entry) {
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.ACCOUNT_SOURCES ->
                            Icons.Filled.Cloud
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.TARIFF ->
                            Icons.Filled.Euro
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.DISPLAY_WALL ->
                            Icons.Filled.Tv
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.HOUSE ->
                            Icons.Filled.Home
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.FORECAST ->
                            Icons.Filled.WbSunny
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.NOTIFICATIONS ->
                            Icons.Filled.Notifications
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.REFRESH_DATA ->
                            Icons.Filled.Refresh
                        fr.sos82.isycloudbuddy.domain
                            .SettingsSection.GUIDE ->
                            Icons.Filled.HelpOutline
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(IsyColors.Surface)
                            .clickable { section = entry }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = IsyColors.Accent,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography
                                    .titleSmall,
                                color = IsyColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                summary,
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = IsyColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            "›",
                            style = MaterialTheme.typography.titleLarge,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp + barInsets.bottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.ACCOUNT_SOURCES) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Settings, "Compte", IsyColors.Accent)
            if (state.demo) {
                Text(
                    "Vous êtes en mode démo, sans compte connecté.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                AccentButton(
                    text = "Quitter la démo",
                    onClick = { vm.logout() },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (state.standalone) {
                Text(
                    "Vous utilisez l'application sans compte " +
                        "Isypower : seules vos sources connectées " +
                        "alimentent l'affichage. Ajoutez un compte " +
                        "quand vous voulez, vos sources, emplacements, " +
                        "renommages et historique sont conservés.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                AccentButton(
                    text = "Ajouter un compte Isypower",
                    onClick = { vm.openLogin() },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                SensorRow("Nom d'utilisateur", state.username ?: "—")
                SensorRow("Centrales découvertes", (state.snapshot?.stations?.size ?: 0).toString())
                Spacer(Modifier.height(8.dp))
                DeleteSourceSection(
                    label = state.username ?: "compte Isypower",
                    kindLabel = "Compte Isypower",
                    onDelete = { vm.logout() },
                    buttonText = "Retirer le compte Isypower",
                    title = "Retirer le compte Isypower ?",
                    summary = "Vos identifiants chiffrés et le " +
                        "cache cloud seront effacés de ce " +
                        "téléphone. Vos sources externes, " +
                        "emplacements, renommages, compteur qui " +
                        "fait foi et historique sont conservés : " +
                        "l'application continuera sans compte, " +
                        "et vous pourrez le reconnecter plus tard.",
                    confirmText = "Retirer",
                )
                Text(
                    "Le retrait efface vos identifiants chiffrés et le " +
                        "cache cloud. Vos sources externes, emplacements, " +
                        "renommages, compteur qui fait foi et historique " +
                        "sont conservés : l'application continue sans " +
                        "compte, et vous pourrez reconnecter le compte " +
                        "plus tard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.REFRESH_DATA) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Refresh, "Rafraîchissement", IsyColors.AccentGreen)
            Text(
                if (state.standalone) {
                    "Sans compte : les sources locales se relisent en " +
                        "continu, les sources cloud externes toutes " +
                        "les ~5 minutes. Ce réglage concerne le cloud " +
                        "Isypower si vous ajoutez un compte."
                } else {
                    "Le cloud Isypower actualise ses données environ " +
                        "toutes les 3 minutes. Intervalle minimum : " +
                        "3 minutes. Les informations qui changent " +
                        "lentement (rapports du mois et de l'année, " +
                        "Wi-Fi, mises à jour) sont relues au plus une " +
                        "fois par heure, et si le serveur demande de " +
                        "ralentir, l'application fait une pause puis " +
                        "reprend seule."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5, 10, 15, 30).forEach { minutes ->
                    FilterChip(
                        selected = state.refreshMinutes == minutes,
                        onClick = { vm.setRefreshMinutes(minutes) },
                        label = { ButtonLabel("$minutes min", compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                            containerColor = IsyColors.SurfaceElevated,
                            labelColor = IsyColors.TextSecondary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.NOTIFICATIONS) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Settings, "Seuils d'alerte SOC", IsyColors.AccentGreen)
            Text(
                "Seuils d'état de charge pour les alertes affichées dans " +
                    "l'application et les notifications. Les prix se règlent " +
                    "dans Réglages → Contrat et tarifs.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = socLow,
                    onValueChange = { socLow = it; settingsSaved = false },
                    label = { Text("SOC bas (%)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    colors = textFieldColors(),
                )
                OutlinedTextField(
                    value = socHigh,
                    onValueChange = { socHigh = it; settingsSaved = false },
                    label = { Text("SOC plein (%)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    colors = textFieldColors(),
                )
            }
            Spacer(Modifier.height(12.dp))
            AccentButton(
                text = if (settingsSaved) "Réglages enregistrés" else "Enregistrer",
                compact = true,
                onClick = {
                    vm.saveUserSettings(
                        state.settings.copy(
                            purchasePriceEurKwh = purchasePrice.replace(',', '.').toDoubleOrNull(),
                            feedInPriceEurKwh = feedInPrice.replace(',', '.').toDoubleOrNull(),
                            socLowPercent = socLow.toIntOrNull()?.coerceIn(0, 100) ?: 15,
                            socHighPercent = socHigh.toIntOrNull()?.coerceIn(0, 100) ?: 95,
                        )
                    )
                    settingsSaved = true
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.DISPLAY_WALL) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Devices, "Affichage Simple / Expert", IsyColors.Accent)
            Text(
                "Simple (par défaut) : l'essentiel, fiches courtes. " +
                    "Expert : tout le détail technique (séries, " +
                    "firmware, tensions, par panneau). Aucun chiffre " +
                    "ne change selon le mode. Bascule aussi en " +
                    "première page (Accueil) et en tête du " +
                    "module Appareils.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            DisplayModeToggle(
                expert = state.settings.expertMode,
                onChange = { vm.setExpertMode(it) },
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Bandeaux translucides",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Switch(
                    checked = state.settings.translucentBars,
                    onCheckedChange = { vm.setTranslucentBars(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = IsyColors.Background,
                        checkedTrackColor = IsyColors.Accent,
                    ),
                )
            }
            Text(
                "Éteint par défaut : bandeaux du haut et du bas " +
                    "opaques, barre flottante comprise. Activé : " +
                    "ils deviennent translucides, le contenu " +
                    "défile dessous et se devine à travers. " +
                    "Aperçu immédiat, haut et bas ensemble.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Style verre",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Switch(
                    checked = state.settings.glassStyle,
                    onCheckedChange = { vm.setGlassStyle(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = IsyColors.Background,
                        checkedTrackColor = IsyColors.Accent,
                    ),
                )
            }
            Text(
                "Éteint par défaut : affichage actuel inchangé. " +
                    "Activé : design verre sur tous les écrans — " +
                    "fond dégradé profond, cartes translucides à " +
                    "bordure lumineuse, boutons qui s'éclairent " +
                    "en cyan SOS82, gros chiffres. Aucun chiffre " +
                    "ne change, aperçu immédiat. Le mode mural " +
                    "garde son rendu propre.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Barre du bas flottante",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Switch(
                    checked = state.settings.floatingBar,
                    onCheckedChange = { vm.setFloatingBar(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = IsyColors.Background,
                        checkedTrackColor = IsyColors.Accent,
                    ),
                )
            }
            Text(
                "Option séparée, éteinte par défaut : barre " +
                    "collée au bord. Activée : barre flottante " +
                    "en verre, décollée des bords, libellés " +
                    "conservés. Elle suit « Bandeaux " +
                    "translucides » : opaque si l'option est " +
                    "éteinte, translucide si elle est allumée. " +
                    "Aperçu immédiat.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        }
        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.HOUSE) {
        HeroCustomSettingsCard(vm, onOpenHeroEditor)
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.ACCOUNT_SOURCES) {
        SourcesCard(vm)
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.TARIFF) {
        TariffSettingsCard(vm)
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.FORECAST) {
        ForecastSettingsCard(vm)
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.NOTIFICATIONS) {
        NotificationSettingsCard(vm)
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.DISPLAY_WALL) {
        WallSettingsCard(
            nightDim = wallNightDim,
            onNightDimChange = onWallNightDimChange,
            onOpenWall = onOpenWall,
            custom = state.wallCustom,
            onCustomChange = { vm.setWallCustom(it) },
        )
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.REFRESH_DATA) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.ContentCopy, "Diagnostic", IsyColors.TextSecondary)
            Text(
                "En cas de souci, copiez ce diagnostic minimal et collez-le dans " +
                    "votre demande d'aide. Il ne contient ni identifiant, ni mot de " +
                    "passe, ni jeton, ni numéro de série, ni adresse IP, ni nom Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = if (copied) "Diagnostic copié" else "Copier le diagnostic",
                compact = true,
                onClick = {
                    clipboard.setText(
                        AnnotatedString(vm.diagnosticText(currentTabLabel, BuildConfig.VERSION_NAME))
                    )
                    copied = true
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }

        if (section == fr.sos82.isycloudbuddy.domain.SettingsSection.GUIDE) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Home, "Guide et à propos", IsyColors.Solar)
            GhostButton(
                text = "Ouvrir le guide",
                compact = true,
                onClick = onOpenGuide,
                modifier = Modifier.fillMaxWidth(),
            )
            if (BuildConfig.TESTER_UPDATES) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Mises à jour testeurs : première carte du " +
                        "Guide et à propos (vérification, " +
                        "téléchargement à la demande).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.sos82_logo),
                    contentDescription = "Logo SOS82",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "SOS82 — Smart Energy & Automation",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = IsyColors.TextPrimary,
                    )
                    Text(
                        "IsyCloudBuddy ${BuildConfig.VERSION_NAME} · licence MIT",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }
        }
        Spacer(Modifier.height(8.dp))
        }
        }
    }
}

@Composable
private fun GuideScreen(
    onBack: () -> Unit,
    updateManager: fr.sos82.isycloudbuddy.update.UpdateManager,
    expertMode: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (LocalGlassStyle.current) {
                    Color.Transparent
                } else {
                    IsyColors.Background
                },
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PAGE_SIDE_MARGIN_DP, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Retour",
                    tint = IsyColors.Accent,
                )
            }
            Text(
                "Guide et à propos",
                style = MaterialTheme.typography.titleLarge,
                color = IsyColors.TextPrimary,
            )
        }

        // v0.3.21 : carte mises à jour testeurs en tout début
        // du Guide et à propos (demande utilisateur, elle était
        // « pommée » dans les Réglages). Invisible en release.
        UpdateGuideCard(updateManager, expertMode)

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Sommaire",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "1 Ajouter vos appareils (pas à pas) · " +
                    "2 Lire et comprendre · 3 Réglages et " +
                    "personnalisation · 4 À propos. Premiers pas · " +
                    "qui se recoupe · Live 2 minutes · Modules et " +
                    "appareils absents · Énergies et taux · Jours, " +
                    "mois et années passés · Statistiques par " +
                    "appareil et par compteur · Contrôles · " +
                    "Affichage Simple / Expert · Module Borne · " +
                    "Module Routeur F1ATB · " +
                    "Maison personnalisée · Emplacements et " +
                    "renommage · Tarifs, Tempo et coûts · " +
                    "Prévision solaire · Notifications et " +
                    "surveillance renforcée · Mode mural et " +
                    "widget · Détection automatique des adresses " +
                    "IP · Sources PV supplémentaires · Compteurs " +
                    "réseau · Titan en mode local · Sans compte " +
                    "Isypower · Vie privée · Limites honnêtes · " +
                    "À propos et crédits. Touchez une section " +
                    "pour la déplier.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        GuideChapter("1 · Ajouter vos appareils, pas à pas")
        GuideCard(
            "Avant de commencer (tous appareils locaux)",
            "1. Connectez le téléphone au Wi-Fi de la maison, le même que vos appareils.\n\n" +
                "2. Ouvrez Appareils, puis « + Ajouter un appareil ».\n\n" +
                "3. Touchez « Détecter sur le réseau » : l'application cherche vos appareils en lecture seule. Touchez un résultat pour pré-remplir le formulaire.\n\n" +
                "4. Si rien n'est détecté, choisissez le type d'appareil dans la liste et saisissez son adresse à la main.\n\n" +
                "5. Touchez « Tester / détecter », vérifiez les valeurs affichées, puis « Enregistrer ».\n\n" +
                "En 5G ou sur un Wi-Fi invité isolé, les appareils locaux sont injoignables : c'est normal, revenez sur le Wi-Fi maison.",
        )
        GuideCard(
            "Compte Isypower (le plus simple)",
            "1. Au premier lancement, acceptez les conditions.\n\n" +
                "2. Saisissez l'e-mail et le mot de passe de votre compte Isypower Cloud, les mêmes que l'application officielle.\n\n" +
                "3. Touchez « Se connecter » : vos centrales, batteries, borne et compteur sont découverts automatiquement, rien d'autre à régler.\n\n" +
                "Vos identifiants restent chiffrés sur le téléphone et ne sont envoyés qu'au cloud Isypower.",
        )
        GuideCard(
            "Sans compte Isypower",
            "1. Au premier lancement, choisissez « Utiliser sans compte ».\n\n" +
                "2. Ajoutez vos équipements un par un depuis Appareils → Ajouter un appareil (Deye, Hoymiles, Shelly, Titan en local…).\n\n" +
                "3. Sans mesure au compteur (Shelly ou équivalent), seule la production est suivie : pas de bilan maison ni de coûts fiables.\n\n" +
                "Vous pourrez ajouter un compte Isypower plus tard, sans perdre vos sources.",
        )
        GuideCard(
            "Deye · Solarman local (recommandé)",
            "1. Vérifiez que le micro-onduleur produit (en journée) et que son logger WiFi est sur votre réseau.\n\n" +
                "2. Appareils → Ajouter un appareil → « Détecter sur le réseau », ou choisissez « Deye · Solarman local » et saisissez l'adresse du logger, port 8899.\n\n" +
                "3. Indiquez le modèle exact lu sur l'étiquette (par exemple SUN-M80G3) : il aide à identifier le bon profil.\n\n" +
                "4. Touchez « Tester / détecter » : les profils connus sont essayés automatiquement en lecture seule, un par un, et le premier qui répond est retenu et nommé.\n\n" +
                "5. Si aucun profil ne répond, la source n'est pas enregistrée : vérifiez le modèle, la production en journée, et qu'aucune autre application (Home Assistant, Solarman) ne lit l'appareil en même temps. En mode Expert, copiez le diagnostic et transmettez-le.\n\n" +
                "Le profil reste changeable ensuite sur la fiche de la source. Aucun compte, aucun cloud.",
        )
        GuideCard(
            "Deye · Solarman Cloud",
            "1. Choisissez « Deye · Solarman Cloud » et saisissez le login et le mot de passe de votre compte Solarman.\n\n" +
                "2. À savoir, en toute honnêteté : Solarman exige en plus des clés d'API personnelles (appId et appSecret, sur demande à service@solarmanpv.com), à saisir une fois en mode Expert. Sans elles, la voie Cloud affiche une erreur explicite.\n\n" +
                "3. La voie Locale, elle, fonctionne sans compte ni clés : préférez-la à la maison, le cloud servant d'accès à distance.",
        )
        GuideCard(
            "Shelly (compteur réseau)",
            "1. Appareils → Ajouter un appareil → « Détecter sur le réseau » : votre Shelly (Pro 3EM, EM…) apparaît, touchez-le.\n\n" +
                "2. Sinon, choisissez le compteur Shelly et saisissez son adresse locale.\n\n" +
                "3. Testez, puis enregistrez. Choisissez ensuite si ce compteur « fait foi » pour le réseau dans les réglages du compteur.\n\n" +
                "En monophasé, une seule pince sur l'arrivée suffit ; les autres pinces peuvent mesurer une production, réglable en mode Expert.",
        )
        GuideCard(
            "Hoymiles · OpenDTU (local)",
            "1. Votre boîtier OpenDTU doit être sur le Wi-Fi maison et voir vos micro-onduleurs Hoymiles.\n\n" +
                "2. Détection automatique, ou adresse du boîtier à la main, port 80.\n\n" +
                "3. Mot de passe seulement si vous avez désactivé l'accès lecture seule dans OpenDTU (utilisateur admin).\n\n" +
                "Attention : OpenDTU ne parle pas aux micro-onduleurs Hoymiles à WiFi intégré (HMS-W) ni aux DTU officiels.",
        )
        GuideCard(
            "Hoymiles WiFi officiel · HMS-W / DTU-WLite (local)",
            "1. Votre micro-onduleur HMS-W (WiFi intégré) ou votre DTU-WLite (relié en radio à vos micro-onduleurs) doit être sur le Wi-Fi maison et produire, en journée.\n\n" +
                "2. Appareils → Ajouter un appareil → « Détecter sur le réseau » : un port 10081 ouvert signale un Hoymiles WiFi probable, touchez-le. Sinon, choisissez « Hoymiles WiFi officiel » et saisissez son adresse à la main, port 10081.\n\n" +
                "3. Aucun login, aucun mot de passe, aucun cloud : touchez « Tester / détecter », vérifiez les micro-onduleurs et valeurs affichés, puis « Enregistrer ».\n\n" +
                "4. La relecture se fait toutes les ~60 s, c'est normal : le DTU impose au moins 32 s entre lectures, et lire plus souvent peut couper son envoi vers le cloud Hoymiles.\n\n" +
                "Attention, en connaissance de cause : ce protocole local est sans authentification sur votre réseau domestique, écriture comprise côté appareil. Cette application ne fait que lire et ne propose aucune commande, même en Expert, mais gardez votre Wi-Fi protégé et n'exposez jamais ce port sur Internet.\n\n" +
                "OpenDTU reste un autre matériel, inchangé : il ne parle pas aux HMS-W, et ce connecteur ne parle pas à OpenDTU.",
        )
        GuideCard(
            "Enphase · Envoy (local)",
            "1. Votre passerelle Envoy / IQ Gateway doit être sur le Wi-Fi maison.\n\n" +
                "2. Détection automatique, ou adresse à la main (port 443 sur les firmwares récents).\n\n" +
                "3. Saisissez votre login et mot de passe Enlighten : l'application demande le jeton à Enphase et le conserve chiffré. Ou collez un jeton manuel si votre compte a la double authentification.\n\n" +
                "La lecture est ensuite 100 % locale, micro-onduleur par micro-onduleur si la passerelle l'autorise.",
        )
        GuideCard(
            "Titan en mode local",
            "1. Votre batterie Titan doit être sur le Wi-Fi maison.\n\n" +
                "2. Appareils → Ajouter un appareil → détection, ou saisie de son adresse à la main.\n\n" +
                "3. Choisissez Automatique (local à la maison, repli cloud à distance), Local ou Cloud, par batterie.\n\n" +
                "La lecture locale est plus rapide et donne des informations supplémentaires (cycles, santé par élément, alarme).",
        )
        GuideCard(
            "Routeur solaire F1ATB (local)",
            "1. Votre routeur F1ATB doit être sur le Wi-Fi maison, avec son interface web accessible.\n\n" +
                "2. Détection automatique, ou adresse à la main.\n\n" +
                "3. Testez : les actions actives (triac, relais) et les températures configurées apparaissent. Le module Routeur n'existe que si un routeur est ajouté.\n\n" +
                "Aucun broker MQTT n'est nécessaire : lecture et forçages passent par l'API locale du routeur, derrière confirmation.",
        )
        GuideCard(
            "Compteur Solarman MR1-D5-W",
            "1. Activez d'abord l'API locale HTTP du compteur, en connaissance de cause : elle est sans mot de passe sur votre réseau local (voir la section Compteurs réseau).\n\n" +
                "2. Détection automatique, ou adresse à la main, port 8080.\n\n" +
                "3. Testez, enregistrez, puis choisissez si ce compteur fait foi pour le réseau.",
        )
        GuideCard(
            "Supprimer une source en double ou en trop",
            "Chaque source ajoutée (Deye, Hoymiles, Enphase, compteur Shelly ou MR1) a un bouton « Supprimer cette source » en bas de son bloc, dans Appareils comme dans Réglages → Compte et sources — même si elle est en échec ou inactive.\n\n" +
                "Une confirmation nomme la source avant suppression : vérifiez que c'est bien le doublon, pas celle qui fonctionne.\n\n" +
                "La suppression efface ses identifiants chiffrés de ce téléphone ; rien n'est modifié sur l'appareil ni dans son cloud, et vous pourrez la rajouter plus tard.",
        )
        GuideChapter("2 · Lire et comprendre")
        GuideCard(
            "Premiers pas",
            "Trois démarrages au premier lancement : connectez-vous " +
                "avec votre compte Isypower Cloud (vos centrales sont " +
                "découvertes automatiquement), utilisez l'application " +
                "sans compte Isypower avec vos seuls équipements " +
                "connectés (voir la section dédiée), ou découvrez en " +
                "mode démo une installation fictive complète, borne " +
                "de recharge incluse — la démo est assumée comme " +
                "fictive, rien n'y est réel. Le bouton « ? » en haut " +
                "de chaque module ouvre ce guide.",
        )
        GuideCard(
            "Bandeaux translucides",
            "C'est une option, éteinte par défaut : Réglages, " +
                "Affichage et mode mural, « Bandeaux " +
                "translucides ». Activée, les bandeaux du haut " +
                "et du bas deviennent translucides : le contenu " +
                "défile dessous et se devine à travers, pour un " +
                "écran qui respire davantage. Au repos, rien " +
                "n'est masqué : le premier élément reste sous le " +
                "bandeau du haut et le dernier au-dessus de " +
                "celui du bas. Les libellés et les icônes " +
                "gardent leur contraste, même au-dessus de la " +
                "photo de votre maison. Éteinte, les bandeaux " +
                "restent opaques, comme avant — barre du bas " +
                "flottante et bandeau du haut en style verre " +
                "compris.",
        )
        GuideCard(
            "Style verre et barre flottante",
            "Deux options, éteintes par défaut : Réglages, " +
                "Affichage et mode mural. « Style verre » " +
                "applique le verre dépoli à tous les écrans : " +
                "fond dégradé bleu profond, cartes " +
                "translucides à bordure lumineuse, boutons qui " +
                "s'éclairent en cyan SOS82, gros chiffres et " +
                "libellés complets. Les pastilles de variation " +
                "du Bilan n'apparaissent que lorsqu'une " +
                "période comparable complète a déjà été lue, " +
                "jamais inventées. « Barre du bas flottante » " +
                "décolle la navigation des bords, en verre, " +
                "libellés conservés ; elle suit « Bandeaux " +
                "translucides » : opaque si l'option est " +
                "éteinte, translucide si elle est allumée. " +
                "Aucun " +
                "chiffre et aucun calcul ne changent, le mode " +
                "mural garde son rendu propre. Éteintes, " +
                "l'application retrouve exactement son " +
                "affichage actuel.",
        )
        GuideCard(
            "Lire la scène de flux",
            "Les flèches animées montrent le sens des flux et leur épaisseur suit la " +
                "puissance. Production PV en jaune, batterie en vert, réseau en bleu, " +
                "borne en violet. « Réseau · import » signifie que vous soutirez du " +
                "réseau, « export » que vous injectez. « Batterie · charge / décharge » " +
                "indique le sens du flux batterie. La puissance de la borne s'ajoute " +
                "à la consommation de la maison (charges totales = maison + borne).",
        )
        GuideCard(
            "Le bilan qui se recoupe",
            "Bilan AC : consommation maison = PV AC (toutes sources retenues) " +
                "+ réseau (import positif, export négatif) − batterie AC − borne. " +
                "Les panneaux branchés sur les batteries chargent en DC, hors " +
                "bilan AC : la pastille indique « charge panneaux » dans ce cas. " +
                "Sans source externe, la maison affichée est le champ du cloud " +
                "Isypower. Dès qu'un micro-onduleur externe (Deye, Hoymiles) " +
                "contribue au PV AC en rôle Ajout ou Remplace, le cloud ignore " +
                "cette production : la maison est alors recalculée depuis le " +
                "bilan AC complet, et la valeur cloud brute reste visible en " +
                "mode Expert avec l'écart. La carte Puissances affiche " +
                "l'équation chiffrée du moment, recoupable à la main.",
        )
        GuideCard(
            "Graphiques et camemberts",
            "Dans le Bilan, les camemberts Répartition de " +
                "la production (vers la maison, la batterie, " +
                "la borne, le réseau) et Répartition de la " +
                "consommation (depuis la production, la " +
                "batterie, le réseau) ne s'affichent que si " +
                "les répartitions lues se recoupent avec le " +
                "total : somme des parts et écart sont " +
                "écrits sous chaque anneau, pourcentages et " +
                "kWh en légende. Les barres 7 jours montrent " +
                "production et consommation des 7 derniers " +
                "jours (rapports cloud datés, sinon vos " +
                "relevés locaux) ; un jour sans donnée n'a " +
                "pas de barre, jamais un zéro inventé. Dans " +
                "Production, les barres par source somment " +
                "la production du jour affichée. Dans " +
                "Batteries, chaque Titan a sa jauge SOC " +
                "0–100 %. La grille des courbes est " +
                "renforcée : traits contrastés, zéro marqué, " +
                "axes kW, heures et % lisibles. Coûts : coût " +
                "d'import et gains affichés en positif, bilan " +
                "net signé et libellé (positif = en votre " +
                "faveur, négatif = à payer ; gains − coût = " +
                "bilan). Un résidu du bilan positif compatible " +
                "avec la charge DC des panneaux Titan est " +
                "libellé « expliqué », sans alerte ; la " +
                "valeur reste affichée.",
        )
        GuideCard(
            "Puissances du jour : Local ou Cloud",
            "Sur l'Accueil, le graphique Puissances du jour " +
                "a deux vues, au choix en haut de la carte " +
                "(choix conservé entre lancements). « Local » : " +
                "vos relevés enregistrés quand l'application " +
                "est ouverte, toutes sources confondues — un " +
                "trou dans la courbe veut dire application " +
                "fermée, rien n'est interpolé. « Cloud » : la " +
                "courbe du jour lue dans le cloud Isypower, " +
                "complète même application fermée, relue à " +
                "votre cadence de rafraîchissement ; " +
                "périmètre Isypower, donc le PV de la " +
                "centrale et non le total toutes sources, et " +
                "vos équipements externes (micro-onduleurs, " +
                "compteur, Titan local) n'y figurent pas — " +
                "ils sont nommés sous le graphique quand " +
                "vous en avez. Si le cloud ne répond pas, " +
                "l'écran le dit et vous pouvez revenir au " +
                "Local en un toucher. Sans compte Isypower, " +
                "seule la vue Local existe. Même principe " +
                "partout : chaque graphique nomme sa source, " +
                "locale ou cloud.",
        )
        GuideCard(
            "Smart Meter Isypower : mono ou triphasé",
            "Si votre Smart Meter Isypower est en monophasé, " +
                "la sonde A est sur la phase Linky (comptage " +
                "réseau) et les sondes B/C remontent des " +
                "puissances de production. Réglez-le dans " +
                "Réglages, section compteur : Monophasé ou " +
                "Triphasé, et le rôle de chaque sonde B/C. " +
                "En mono, le réseau des graphiques est la " +
                "sonde A seule et la production B/C " +
                "s'affiche en séries nommées, hors total PV " +
                "pour éviter tout double comptage. En tri, " +
                "le réseau est L1 + L2 + L3 avec le détail " +
                "et la consommation du jour par phase " +
                "(calculée depuis la courbe, libellée " +
                "comme telle). Non réglé : rien ne change.",
        )
        GuideCard(
            "Énergies et taux",
            "Jour, mois, année et total : production, consommation, import, export, " +
                "charge et décharge batterie, borne de recharge (additive, hors " +
                "consommation maison). " +
                "Couverture et autoconsommation sont recalculées depuis les " +
                "énergies (bornées 0–100 %) ; les autres taux du cloud " +
                "sont affichés tels quels, le brut en mode Expert.",
        )
        GuideCard(
            "Jours, mois et années passés",
            "Dans Bilan et Production (courbes), les flèches et " +
                "le sélecteur de date naviguent dans les jours, " +
                "mois et années passés. Avec un compte Isypower, " +
                "les énergies, répartitions, taux et la courbe du " +
                "jour sont lus dans le cloud, comme l'application " +
                "officielle (périmètre Isypower : la production " +
                "externe Deye/Hoymiles n'y figure pas, elle est " +
                "affichée séparément quand l'historique local la " +
                "connaît). En complément : vos relevés locaux " +
                "depuis l'installation (40 jours, contrôle en " +
                "mode Expert), l'énergie du jour lue chez chaque " +
                "source PV, et l'import/export lus dans la " +
                "mémoire d'un compteur Shelly local, affichés à " +
                "côté avec l'écart. Sans compte, seuls " +
                "l'historique local et le Shelly répondent. Si le " +
                "cloud ne renvoie rien pour une date trop " +
                "ancienne, l'écran le dit plutôt que d'inventer. " +
                "Chaque valeur porte sa source : lue, calculée " +
                "ou estimation. " +
                "Astuce Réglages : l'engrenage en haut ouvre un " +
                "index de 8 entrées avec recherche (tapez par " +
                "exemple « tempo », « mural » ou « abonnement »), " +
                "chaque entrée ouvre sa sous-page courte ; le " +
                "bouton retour revient à l'index, puis ferme. " +
                "Pendant une lecture cloud, les réglages " +
                "batteries restent actifs : seul l'envoi d'une " +
                "commande les grise, et il part à la fin de la " +
                "lecture en cours.",
        )
        GuideCard(
            "Live 2 minutes",
            "Le bouton Live demande au cloud Isypower un relevé " +
                "rapide (~6 secondes) pendant exactement " +
                "2 minutes, sans renouvellement automatique : " +
                "compte à rebours affiché, second toucher pour " +
                "arrêter, retour ensuite à la cadence réglée " +
                "(~3 minutes par défaut). Les sources locales " +
                "se synchronisent sur ses vagues (Hoymiles " +
                "OpenDTU ~6 s, Deye local à son rythme ~30 s) " +
                "et l'âge de chaque relevé est affiché pendant " +
                "le Live. Sans compte, pas de Live cloud : les " +
                "sources locales se relisent déjà en continu.",
        )
        GuideCard(
            "Modules et appareils absents",
            "Glissez le doigt de gauche à droite ou " +
                "l'inverse pour passer d'un module à l'autre, " +
                "ou touchez la barre du bas : les deux " +
                "restent synchronisés. " +
                "Accueil, Production, Batteries, Bilan, Appareils, " +
                "plus Borne seulement si une borne est " +
                "détectée, et Batteries seulement si une " +
                "batterie existe. Règle générale : un appareil " +
                "qui n'existe pas dans votre installation " +
                "n'est mentionné nulle part — ni page " +
                "principale, ni statistiques, ni modules, ni " +
                "ligne à zéro. En revanche, un appareil " +
                "présent mais injoignable ou sans donnée ce " +
                "jour-là est signalé honnêtement (figé, hors " +
                "ligne, pas de stats ce jour-là).",
        )
        GuideCard(
            "Batteries : Vue, Commandes, Planification",
            "La page Batteries a trois sous-onglets. « Vue » : " +
                "les chiffres uniquement (état de charge, " +
                "puissance, panneaux Titan, charge et décharge " +
                "du jour, une carte par Titan), aucun bouton — " +
                "vous pouvez faire défiler sans risquer de " +
                "déclencher une commande. En mode Expert, le " +
                "« Détail technique » de chaque Titan se déplie " +
                "au toucher. « Commandes » : uniquement les " +
                "réglages (mode Intelligent / Manuel / " +
                "Calendrier, puissances, niveau min, prise " +
                "secours, LED), chacun derrière votre " +
                "confirmation. Si vous avez plusieurs Titan, " +
                "choisissez-la en haut de l'onglet Commandes : " +
                "une seule s'affiche à la fois. L'état des " +
                "LED se lit à la couleur du petit bouton " +
                "unique « Allumer les LED » ou « Éteindre " +
                "les LED » (vert = allumées, sombre = " +
                "éteintes, orange = en cours), " +
                "selon l'état lu en local si la Titan est " +
                "configurée en mode local, car le cloud ne " +
                "le remonte pas ; sans lecture locale, il " +
                "est dit non remonté plutôt qu'inventé. " +
                "La commande part en local en priorité, le " +
                "cloud seulement si le local est " +
                "indisponible. Après la bascule, l'état " +
                "est relu en local " +
                "sur cette seule Titan, sans relire tout le " +
                "cloud ; pendant ce temps, « en cours » est " +
                "affiché et un halo pulse autour du bouton " +
                "et du panneau, car l'appareil met " +
                "quelques secondes à appliquer : un éclair " +
                "vert signale l'état relu confirmé, un " +
                "retour orange discret un état non " +
                "confirmé. Le même halo accompagne les " +
                "autres commandes (Titan, borne, limiteur " +
                "Deye). Le message de résultat s'efface " +
                "tout seul après quelques secondes. " +
                "En mode Expert, un diagnostic " +
                "discret sous le bouton dit la voie " +
                "utilisée et ce que la relecture locale " +
                "a vu ; deux boutons de test Expert " +
                "permettent d'essayer le local seul ou " +
                "le cloud seul. Sans compte Isypower, " +
                "seule la LED locale reste possible. " +
                "La configuration du mode " +
                "local des Titan se fait dans Appareils. " +
                "La gestion des programmes batteries " +
                "se fait dans l'onglet Planification, " +
                "en tête de page."
        )
        GuideCard(
            "Planification des modes batteries",
            "Troisième sous-onglet de Batteries. En tête, " +
                "« Programmes (cloud Isypower) », par " +
                "Titan si vous en avez plusieurs : la " +
                "liste de vos programmes lus dans le " +
                "cloud, l'anneau 24 h du programme " +
                "sélectionné, le mode actuel et le " +
                "niveau minimum. Hors phases, le " +
                "pilotage automatique prend le relais ; " +
                "aucun SOC cible n'existe par phase, " +
                "l'énergie vaut puissance × durée. " +
                "Vous pouvez activer un programme " +
                "(sélection et passage en mode " +
                "Calendrier), revenir au pilotage " +
                "Intelligent, modifier, créer ou " +
                "supprimer un programme — suppression " +
                "définitive, avec avertissement " +
                "renforcé si c'est le programme " +
                "sélectionné — et partir de modèles " +
                "prêts (HC nuit + auto jour, Tempo " +
                "rouge, Décharge matin), pré-remplis " +
                "et ajustables. Chaque envoi est " +
                "confirmé par un résumé puis relu " +
                "depuis le cloud ; en cas de refus, " +
                "le message le dit et rien n'est " +
                "réessayé automatiquement. Le cloud " +
                "exécute le programme même téléphone " +
                "éteint. En Expert, un diagnostic " +
                "discret replié donne les valeurs de " +
                "planification et le dernier résultat " +
                "daté, sans identifiant ; si la " +
                "suppression normale était refusée, " +
                "des formes de suppression de repli y " +
                "sont proposées, une par bouton, sur " +
                "le programme témoin que vous " +
                "désignez. Sans compte ou en " +
                "démo, aucun programme fictif n'est " +
                "affiché. Le programme actif est en " +
                "haut avec son anneau 24 h, chaque " +
                "autre programme a aussi son petit " +
                "anneau pour les distinguer d'un coup " +
                "d'œil. Le modèle Tempo rouge charge " +
                "en heures creuses et laisse le " +
                "pilotage automatique en heures " +
                "pleines ; la décharge fixe est une " +
                "variante optionnelle. La veille d'un " +
                "jour rouge, si votre programme Tempo " +
                "désigné n'est pas actif, une alerte " +
                "vous propose de l'activer, jamais de " +
                "bascule silencieuse ; après le jour " +
                "rouge, le retour au programme " +
                "habituel vous est proposé de même. " +
                "En dessous, en repli, les règles locales " +
                "de cette " +
                "application, distinctes : des règles " +
                "que vous créez et activez, par exemple " +
                "« Tempo rouge demain : charger de 22 h à 6 h " +
                "à 1 500 W jusqu'à 90 %, retour Intelligent " +
                "ensuite ». Chaque règle a une plage horaire " +
                "(traversant minuit si besoin), des jours, une " +
                "condition éventuelle (couleur Tempo du jour " +
                "ou du lendemain, heures creuses ou pleines), " +
                "une action (Intelligent, charge ou décharge " +
                "manuelle jusqu'à un SOC cible, veille, niveau " +
                "min relevé), les batteries concernées et, en " +
                "Expert, une priorité en cas de conflit. Si la " +
                "couleur Tempo n'est pas encore connue, la " +
                "règle ne s'applique pas. Des modèles prêts à " +
                "l'emploi (Tempo rouge demain, niveau min les " +
                "jours blanc/rouge, HC/HP quotidien) sont " +
                "pré-remplis et ajustables, avec un résumé à " +
                "confirmer avant activation. Le camembert " +
                "« Votre journée planifiée » montre l'anneau " +
                "24 h de vos plages et l'aperçu de la semaine ; " +
                "les segments translucides dépendent de la " +
                "couleur Tempo. Fiabilité : si vous autorisez " +
                "les alarmes exactes (bouton dans l'onglet), " +
                "l'appareil se réveille à la minute de chaque " +
                "échéance, application fermée comprise ; sinon " +
                "les échéances sont évaluées en différé, avec " +
                "quelques minutes de retard possibles, et " +
                "l'onglet le dit. Pour une tablette murale " +
                "branchée en continu, le mode tablette garde " +
                "un service permanent discret qui évalue les " +
                "règles en continu. Après un redémarrage ou " +
                "une coupure, les règles sont réarmées et " +
                "l'état actuel est évalué ; une échéance " +
                "manquée est notée au journal, sans action " +
                "rétroactive surprise. Limite honnête : les " +
                "règles sont évaluées sur votre appareil, qui " +
                "doit être allumé et connecté aux heures " +
                "dites ; en cas d'échec, nouvelle tentative " +
                "bornée, puis journal et notification, jamais " +
                "de boucle. « Tout suspendre » arrête tout " +
                "sans envoyer de commande. Sans compte " +
                "Isypower, la planification est indisponible " +
                "(lecture seule locale).",
        )
        GuideCard(
            "Statistiques par appareil et par compteur",
            "Dans le Bilan, « Statistiques par appareil » : " +
                "touchez un appareil (chaque batterie, " +
                "micro-onduleur, borne, source Deye/Hoymiles) " +
                "pour ajouter ou retirer ses stats de la " +
                "période, sélection conservée. Au jour " +
                "seulement pour le détail par appareil : le " +
                "cloud ne ventile pas par mois/année, et la " +
                "charge/décharge n'est pas ventilée par " +
                "batterie — l'écran le dit. « Compteurs " +
                "réseau — comparaison » affiche import/export " +
                "de chaque compteur présent (cloud Isypower, " +
                "chaque Shelly, MR1) côte à côte avec l'écart " +
                "face au compteur qui fait foi, sans jamais " +
                "mélanger les périmètres.",
        )
        GuideCard(
            "Emplacements et renommage",
            "Chaque appareil et chaque source a un emplacement " +
                "Toit, Sol ou Autre (libellé libre : Pergola, " +
                "Garage, Façade…) choisi dans sa fiche ou à " +
                "l'ajout ; les totaux par emplacement se " +
                "recoupent avec le total. L'emplacement " +
                "physique reste distinct du circuit " +
                "électrique : les panneaux d'une batterie " +
                "chargent en DC quel que soit l'emplacement. " +
                "Tous les appareils se renomment (nom 100 % " +
                "local, jamais écrit vers les clouds, nom " +
                "vide = retour au nom d'origine), utilisé " +
                "partout : modules, courbes, alertes.",
        )
        GuideCard(
            "Contrôles",
            "Batterie : LED, niveau min de décharge, mode de contrôle " +
                "(Intelligent / Manuel / Calendrier), mode manuel, puissances max et " +
                "manuelles, prise secours, calibration. Compteur : blocage et limite " +
                "d'injection. Borne : démarrage/arrêt, mode " +
                "(Intelligent / Manuel / Hybride), options réseau et batterie, " +
                "puissance de charge max, délestage, priorité de charge " +
                "(Borne ou Titan). Touchez un libellé de commande " +
                "pour une petite explication en pop. Chaque envoi demande " +
                "votre confirmation. La LED part en local en " +
                "priorité (cloud en repli seulement) ; les " +
                "autres commandes Titan restent cloud à ce " +
                "stade, état relu ensuite.",
        )
        GuideCard(
            "Affichage Simple / Expert",
            "Le sélecteur en tête de l'accueil (aussi dans les " +
                "Réglages et en tête d'Appareils) bascule " +
                "immédiatement partout. Simple : l'essentiel, " +
                "pour tout le monde. Expert : le maximum " +
                "d'informations — paramètres Wi-Fi par appareil " +
                "(réseau, signal, adresse IP, canal si le cloud " +
                "le remonte), firmware, badge « Mise à " +
                "jour disponible » lu dans le cloud " +
                "(lecture seule : aucune mise à jour " +
                "n'est déclenchée depuis l'application ; " +
                "l'alerte peut être oubliée pour la " +
                "journée et réapparaît le lendemain), " +
                "numéro de série masqué " +
                "révélable au toucher, champs bruts, écarts et " +
                "diagnostic de l'historique cloud (replié " +
                "quand tout va bien). Aucun chiffre " +
                "ne change selon le mode, seule la densité " +
                "d'information. Dans Appareils, Simple tient " +
                "en lignes compactes : un appareil hors ligne " +
                "ou en échec est teinté en rouge, l'icône " +
                "Wi-Fi porte sa valeur en dBm quand elle est " +
                "remontée, et un micro-onduleur hors ligne " +
                "dit sa dernière lecture connue ; le détail " +
                "complet des Titan et des sources est en " +
                "Expert. Sur la courbe Puissances du " +
                "jour, touchez une série de la légende pour " +
                "l'afficher ou la masquer (PV, maison, borne, " +
                "batterie, réseau, SOC de chaque batterie " +
                "séparément) ; votre choix est conservé et " +
                "l'échelle suit les séries visibles.",
        )
        GuideCard(
            "Module Borne",
            "Si une borne de recharge est découverte, elle a son module " +
                "dédié dans la barre du bas (et la pastille Borne de " +
                "l'accueil y conduit), en trois sous-onglets comme " +
                "Batteries. « Vue » : état et puissance en tête, " +
                "énergie du jour lue dans le cloud, statistiques de " +
                "charge par jour avec courbe à échelles et coût " +
                "estimé libellé selon vos plages HC, aucun " +
                "contrôle ; en mode Expert, le « Détail " +
                "technique » déplie mois/année/total. " +
                "« Commandes » : uniquement les contrôles, " +
                "derrière confirmations. « Planification » : " +
                "les programmes de charge du mode Hybride, " +
                "lus et enregistrés dans le cloud, avec " +
                "anneau 24 h, jours et périodes Manuel, " +
                "Veille ou Intelligent. Vous pouvez créer, " +
                "modifier, activer, désactiver et supprimer " +
                "un programme : chaque envoi est confirmé " +
                "par un résumé, puis relu et comparé, sans " +
                "réessai automatique en cas de refus. " +
                "Accessible en mode Hybride seulement : " +
                "dans un autre mode, l'écran le dit et " +
                "propose la bascule, jamais silencieuse. " +
                "Hors plages : intelligent, solaire " +
                "d'abord. Les caractéristiques de la borne " +
                "(puissances min/max, pas de réglage, options, " +
                "priorité de charge) sont dans sa fiche " +
                "Appareils, valeurs lues seulement. " +
                "En tête de la Vue, une " +
                "illustration de véhicule en charge, " +
                "remplaçable par la photo de votre véhicule via la " +
                "petite icône crayon en coin de l'image " +
                "(100 % locale, jamais envoyée, métadonnées " +
                "retirées, assombrissement réglable, retour à " +
                "l'illustration en un toucher). Le cloud " +
                "n'expose ni " +
                "l'énergie de session séparément, ni le branchement du " +
                "véhicule : l'application le dit au lieu d'inventer. " +
                "Sans borne, le module n'apparaît pas.",
        )
        GuideCard(
            "Module Routeur F1ATB",
            "Si vous ajoutez un routeur solaire F1ATB dans " +
                "Appareils (détection automatique ou adresse " +
                "saisie), il a son module dédié dans la barre " +
                "du bas, en deux sous-onglets comme Batteries. " +
                "« Vue » : puissance routée, soutirée/injectée " +
                "vues par le routeur, températures configurées " +
                "avec leurs noms, ouverture de chaque action " +
                "active, aucun contrôle. L'énergie routée du " +
                "jour est calculée depuis le compteur cumulé " +
                "lu sur le routeur (son compteur journalier " +
                "est sur-compté après une coupure, comme le " +
                "signale l'intégration de référence) ; le " +
                "premier jour peut être partiel et c'est " +
                "indiqué. La puissance routée est déjà comptée " +
                "dans la consommation de la maison par votre " +
                "compteur réseau : elle est affichée en " +
                "information, jamais additionnée une seconde " +
                "fois, et le Bilan la montre en « dont routée " +
                "(info) ». « Commandes » : par action active " +
                "uniquement, forçage Auto / Marche forcée / " +
                "Arrêt forcé avec durée (retour automatique " +
                "par le routeur), ouverture max, ouverture " +
                "forcée, marche forcée en watts après " +
                "calibration de la puissance max, forme " +
                "d'onde en réglages avancés. Chaque envoi " +
                "demande une confirmation résumée, puis le " +
                "routeur est relu pour confirmer l'effet. " +
                "Routeur hors tension : état normal, pas une " +
                "alerte, tout se remplit à la remise sous " +
                "tension. L'API locale du routeur n'a pas de " +
                "mot de passe et n'est joignable que sur votre " +
                "réseau domestique ; l'application ne contacte " +
                "que l'adresse du routeur que vous avez " +
                "saisie ou détectée, aucun broker, aucun " +
                "cloud. Sans routeur ajouté, le module " +
                "n'apparaît pas.",
        )
        GuideCard(
            "Maison personnalisée",
            "Réglages → Maison personnalisée : choisissez la photo de " +
                "votre maison, elle remplace l'illustration de " +
                "l'accueil et du mode mural. Elle reste 100 % sur ce " +
                "téléphone, jamais envoyée, métadonnées retirées à " +
                "l'import ; assombrissement réglable pour garder les " +
                "pastilles lisibles, suppression possible à tout " +
                "moment. L'opacité des pastilles se règle au " +
                "curseur (62 % léger, 85 % ancien niveau plus " +
                "opaque), aperçu immédiat. « Placer les " +
                "équipements » déplace au doigt les épingles " +
                "panneaux, batteries, compteur, borne, réseau et " +
                "maison, sur votre photo comme sur l'illustration " +
                "par défaut affichée ; les pastilles se placent " +
                "automatiquement à côté avec un trait de rappel, " +
                "sans se chevaucher. Réinitialisation des " +
                "positions possible en un toucher.",
        )
        GuideCard(
            "Séparation toit / sol : par appareil ou partage simple",
            "Deux modes, au choix dans Réglages → Prévision solaire → Vos champs de panneaux.\n\n" +
                "Par appareil (défaut) : précis, chaque appareil déclare son emplacement (toit, sol, pergola…).\n\n" +
                "Partage simple : si un même appareil mesure toit et sol ensemble, le total est réparti au prorata des kWc déclarés, libellé « estimé ». Le total mesuré ne change pas et le détail se recoupe.\n\n" +
                "Une pergola compte sur le toit pour l'image de la maison : il n'y a pas de variante graphique pergola.",
        )
        GuideChapter("3 · Réglages et personnalisation")
        GuideCard(
            "Tarifs, Tempo et coûts",
            "Dans les Réglages, choisissez votre contrat (Base, HP/HC ou Tempo) " +
                "et ajustez les prix : les valeurs par défaut sont la grille EDF " +
                "de référence datée, sans mise à jour automatique. Heures " +
                "creuses : jusqu'à deux plages par jour (par exemple nuit + " +
                "midi), et horaires distincts été / hiver avec bascule " +
                "automatique aux dates que vous choisissez (Réglages → " +
                "Contrat et tarifs) ; le total d'heures creuses par jour " +
                "est affiché, les chevauchements sont signalés et bloquent " +
                "l'enregistrement. Heures super " +
                "creuses : poste optionnel désactivé " +
                "par défaut, prix et plage éditables, " +
                "prioritaire sur les heures creuses " +
                "en cas de recouvrement, découpé à " +
                "part dans les coûts ; désactivé, " +
                "rien ne change. La carte Tarif en cours affiche les " +
                "plages du jour et le prochain changement HP/HC. La couleur " +
                "Tempo du jour et du lendemain est récupérée automatiquement " +
                "(calendrier-tempo.fr, repli api-couleur-tempo.fr), avec saisie manuelle de secours. Le " +
                "cloud ne donnant pas la répartition HP/HC, le Bilan distingue " +
                "le relevé local (vos échantillons horodatés, couverture " +
                "affichée) et l'estimation, toujours libellée comme telle.",
        )
        GuideCard(
            "Prévision solaire",
            "La prévision (Open-Meteo, CC BY 4.0, sans clé) " +
                "estime la production du jour et du lendemain " +
                "depuis votre ville ou code postal et la " +
                "puissance crête de chaque champ de panneaux " +
                "déclaré (toit, sol, autre champ déclaré dans " +
                "le champ le plus proche), orientation et " +
                "inclinaison comprises. Seule la position " +
                "saisie part vers Open-Meteo, sans identifiant, " +
                "aucune permission de localisation. Le résumé " +
                "s'affiche sous l'image de la maison, à " +
                "l'accueil et en mode mural ; touchez-le pour " +
                "ouvrir le module Production. Un champ de " +
                "panneaux décoché (toit ou sol) disparaît de " +
                "l'accueil : ni flux, ni détail, même si une " +
                "production est mesurée ; le total PV reste le " +
                "total réel, avec la mention « part masquée " +
                "incluse » quand une part est retirée de " +
                "l'affichage. L'illustration de la maison " +
                "suit automatiquement vos champs cochés : " +
                "panneaux sur le toit, au sol, ou les deux. " +
                "Si aucun des deux n'est coché, la villa " +
                "avec panneaux sur le toit s'affiche. Si " +
                "vous avez inséré votre propre photo, elle " +
                "reste affichée telle quelle.",
        )
        GuideCard(
            "Notifications et surveillance renforcée",
            "Les notifications sont locales, sans serveur push " +
                "et sans widget requis, application fermée " +
                "comprise : vérifiées à chaque rafraîchissement " +
                "et toutes les ~15 minutes en arrière-plan si " +
                "vous les activez (batterie faible/pleine, " +
                "appareil hors ligne, Tempo rouge demain, fin " +
                "de charge, export important prolongé ; " +
                "anti-spam par transition, une alerte ne se " +
                "répète pas tant que la situation dure). " +
                "Micro-onduleurs : leur déconnexion en fin " +
                "de production est normale, l'alerte hors " +
                "ligne n'est donc émise qu'en journée " +
                "(lever/coucher à votre position de " +
                "prévision, marge de 30 min ; fenêtre par " +
                "défaut 7 h 30 – 20 h 30 sans position), " +
                "réglable dans Réglages → Notifications. " +
                "Option « Surveillance renforcée » (Réglages → " +
                "Notifications, désactivée par défaut) : " +
                "alertes quasi immédiates, notification " +
                "discrète permanente avec bouton d'arrêt, " +
                "consommation de batterie du téléphone en " +
                "contrepartie. Le cloud Isypower reste relu à " +
                "sa cadence réglée (~3 minutes), les sources " +
                "locales chaque minute environ. Arrêt depuis " +
                "les Réglages ou la notification ; après un " +
                "redémarrage du téléphone, reprise si Android " +
                "le permet, sinon à la prochaine ouverture. " +
                "La démo est exclue.",
        )
        GuideCard(
            "Mode mural et widget",
            "Le mode mural affiche la maison en plein écran " +
                "paysage, écran allumé, photo personnalisée " +
                "comprise si vous en avez une. Le widget " +
                "Android montre PV, maison, réseau, batterie " +
                "et borne — seulement les équipements présents " +
                "— sur votre écran d'accueil, alimenté par les " +
                "rafraîchissements d'arrière-plan. Bouton Mural " +
                "en première page, à droite du sélecteur " +
                "Simple/Expert. Dans Réglages → Mode mural, " +
                "l'interrupteur Rendu sobre donne la maison " +
                "plein écran, la colonne droite épurée centrée " +
                "et l'heure en très gros, sans prévision ni " +
                "tarif ni statistiques ; le préréglage Épuré " +
                "l'applique en un toucher, sans perdre vos " +
                "réglages prévision et tarif du mural normal, " +
                "retrouvés en coupant le rendu sobre. " +
                "L'interrupteur Afficher les chiffres à " +
                "droite montre ou masque les chiffres, dans " +
                "les deux rendus ; leur taille s'adapte à " +
                "l'écran, grande sur tablette, réduite sur " +
                "téléphone.",
        )
        GuideCard(
            "Mises à jour des appareils Isypower",
            "En fin de page Accueil, la carte « Mises à jour " +
                "des appareils Isypower » liste chaque appareil " +
                "de votre installation avec sa version actuelle " +
                "et son état : à jour, ou mise à jour " +
                "disponible. La vérification se fait uniquement " +
                "au lancement de l'application, en lecture " +
                "seule : aucune mise à jour n'est déclenchée " +
                "par IsyCloudBuddy, elle se lance depuis " +
                "l'application officielle.",
        )
        GuideCard(
            "Détection automatique des adresses IP",
            "Dans Appareils → Ajouter un appareil, le bouton « Détecter " +
                "sur le réseau » cherche vos appareils locaux (compteur " +
                "Shelly, boîtier OpenDTU, batteries Titan, compteur MR1, " +
                "logger Deye, Hoymiles WiFi officiel) sur votre Wi-Fi " +
                "maison : annonces mDNS et " +
                "scan du réseau local, uniquement quand vous touchez le " +
                "bouton, en lecture seule et sans rien envoyer à " +
                "l'extérieur. Touchez un résultat pour pré-remplir le " +
                "formulaire et lancer son test de connexion. Le même " +
                "bouton existe dans chaque formulaire d'ajout local. " +
                "La saisie manuelle reste toujours possible ; en 5G ou " +
                "sur un réseau invité isolé, la détection ne trouvera " +
                "rien : connectez le téléphone au Wi-Fi de la maison.",
        )
        GuideCard(
            "Sources PV supplémentaires (Deye, Hoymiles)",
            "Dans Appareils → Ajouter un appareil (ou Réglages → " +
                "Sources), ajoutez des micro-onduleurs Deye en " +
                "local (recommandé, comme Home Assistant : adresse " +
                "du logger, port 8899, sans compte ; les profils " +
                "connus sont essayés automatiquement en lecture " +
                "seule et le premier qui répond est retenu, " +
                "changeable ensuite sur la fiche de la source) " +
                "ou via le cloud Solarman, ou Hoymiles via " +
                "un boîtier OpenDTU local. Par défaut, une source est en affichage seul : " +
                "les totaux restent ceux d'Isypower, sans double " +
                "comptage. Choisissez ensuite si elle remplace le PV " +
                "toit ou s'y ajoute comme champ distinct. " +
                "Deye/Solarman : l'API n'est pas activée par défaut, " +
                "demandez son activation à Solarman " +
                "(service@solarmanpv.com, centre de données " +
                "international) ; vous recevrez un appId et un " +
                "appSecret personnels à saisir dans l'application " +
                "uniquement. Lecture au plus toutes les 5 minutes " +
                "(quota gratuit 200 000 appels/an, logger toutes les " +
                "~5 minutes). " +
                "OpenDTU : adresse IP du boîtier sur votre réseau " +
                "local, même Wi-Fi que le téléphone, aucun cloud ; " +
                "mot de passe seulement si l'accès lecture seule est " +
                "désactivé. Attention : OpenDTU ne parle pas aux " +
                "micro-onduleurs Hoymiles à WiFi intégré (HMS-W) ni " +
                "aux DTU officiels, qui utilisent un protocole " +
                "propriétaire différent, lu par le connecteur " +
                "« Hoymiles WiFi officiel » ci-dessus (adresse " +
                "locale, port 10081, sans login, lecture seule, " +
                "relecture ~60 s car le DTU impose au moins 32 s " +
                "entre lectures ; protocole sans authentification " +
                "sur le réseau domestique, aucune commande " +
                "proposée). " +
                "Cadences de relecture au premier plan : Hoymiles/" +
                "OpenDTU toutes les ~8 secondes (quasi-live, ~6 " +
                "secondes pendant le mode live Isypower, synchronisé " +
                "sur ses vagues), Deye Solarman local toutes les " +
                "~30 secondes par défaut (rythme du logger, plus " +
                "lent). En mode Expert, la fiche de la source Deye " +
                "permet de choisir 10, 15, 30 ou 60 secondes ; " +
                "réserve : en dessous de 30 secondes, risque de " +
                "pilonnage et de saturation du logger, surtout si " +
                "Home Assistant le lit aussi, avec erreurs et " +
                "valeurs figées possibles. En mode Expert, la " +
                "fiche d'un micro-onduleur affiche tout ce qui " +
                "est lu : panneaux distincts (puissance, tension, " +
                "courant, énergies), température, limiteur de " +
                "puissance et réseau AC quand l'appareil les " +
                "remonte ; une valeur absente n'est jamais " +
                "mentionnée. Pour un Deye en local, le limiteur " +
                "se règle aussi en Expert (0 à 100 %, confirmation " +
                "avant envoi, valeur relue ensuite). En Simple, aucun " +
                "sélecteur : la cadence choisie reste appliquée. " +
                "L'âge " +
                "de chaque relevé est affiché ; au-delà du double " +
                "de la cadence attendue, il passe en orange « Figé " +
                "depuis… ». Le module Production affiche les courbes " +
                "du jour par source pour vérifier les remontées : " +
                "un trou dans une courbe est une période sans " +
                "relevé, rien n'est interpolé. " +
                "La puissance nominale affichée est celle rapportée " +
                "par l'onduleur ; une limite de bridage (par ex. " +
                "50 % d'un 2000 W = 1000 W) est affichée à part, " +
                "jamais confondue avec la nominale.",
        )
        GuideCard(
            "Compteurs réseau (Shelly, Solarman MR1)",
            "Dans Appareils → Ajouter un appareil (ou Réglages → " +
                "Sources), ajoutez un compteur Shelly Smart Meter " +
                "(local, cloud Shelly ou automatique avec repli " +
                "cloud en 5G) ou un logger Solarman MR1-D5-W " +
                "MaterFrance en local (activez d'abord son API " +
                "locale HTTP dans l'app Solarman/IzyPower). Le " +
                "sélecteur « Compteur réseau qui fait foi » choisit " +
                "la source de l'affichage réseau : Isypower par " +
                "défaut, Shelly ou Solarman si vous préférez leur " +
                "mesure au point de raccordement. Signe : positif " +
                "= import, négatif = export ; si votre pince est " +
                "posée à l'envers, activez « pince inversée ». " +
                "L'import/export du jour d'un Shelly local sont lus " +
                "dans l'historique interne du compteur ; à défaut, " +
                "calculés par différence d'index et libellés " +
                "comme tels. " +
                "Pince réseau (Shelly) : par défaut le total des " +
                "3 phases/canaux fait foi. Si votre arrivée est " +
                "monophasée sur une pince et que les autres " +
                "mesurent des lignes d'appareils en aval, choisissez " +
                "cette pince seule dans la fiche du compteur (mode " +
                "Expert ; en Simple le choix reste appliqué, " +
                "sans sélecteur) : elle " +
                "seule alimente le réseau, le bilan et les " +
                "import/export, et les autres deviennent des " +
                "« lignes mesurées » renommables (par exemple " +
                "Chauffe-eau), affichées hors bilan car déjà " +
                "comptées dans l'arrivée. Sans ce choix, ces " +
                "appareils seraient comptés deux fois. Si la voie " +
                "lue n'expose pas la pince seule, l'app le dit et " +
                "affiche le total tel quel ; le choix est toujours " +
                "effectif en lecture locale. Lecture seule, " +
                "identifiants chiffrés dans l'app uniquement. " +
                "Compteurs Indevolt SMD1/SMD3 : à venir, " +
                "non intégrés pour le moment. Ils ne " +
                "fonctionnent pas en autonomie et se lisent " +
                "à travers une batterie Titan ou Indevolt ; " +
                "seules la connexion et la puissance sont " +
                "prouvées, sans énergie import/export ni " +
                "détail par phase. En l'état, ils ne peuvent " +
                "donc ni faire foi ni alimenter le Bilan.",
        )
        GuideCard(
            "Titan en mode local",
            "Dans Appareils, section « Titan en mode local » " +
                "(ou Appareils → Ajouter un appareil → " +
                "Titan — mode local), déclarez l'adresse IP locale " +
                "de chaque Titan (visible dans l'app Isypower via " +
                "l'icône Wi-Fi de l'appareil ; réservez-la dans " +
                "votre box si possible), testez, puis choisissez " +
                "par Titan : Automatique (local à la maison toutes " +
                "les ~5 s, repli cloud Isypower dehors), Local, ou " +
                "Cloud Isypower. SOC, panneaux par chaîne et " +
                "températures viennent alors directement de la " +
                "batterie, sans double comptage avec le cloud. " +
                "Lecture seule : les contrôles restent ceux du " +
                "cloud, derrière confirmations. En local, la " +
                "fiche de chaque Titan (Appareils, et détail " +
                "technique Expert de la Vue Batteries) affiche " +
                "aussi, quand la batterie les remonte : ses " +
                "cycles et SOH de l'élément maître " +
                "et de chaque module d'extension " +
                "(Links) qui les remonte, " +
                "son rôle dans le cluster (maître/esclave) et " +
                "la connexion de son compteur avec sa " +
                "puissance. Valeur non remontée = aucune " +
                "mention. Si un micro-onduleur est branché " +
                "sur la prise backup d'une Titan en mode " +
                "production, il s'affiche dans la Vue " +
                "Batteries et sur la fiche Titan (puissance " +
                "et énergie du jour lues en local, cumul en " +
                "Expert), en information hors total PV pour " +
                "éviter tout double comptage, avec sa série " +
                "« Micro backup (info) » dans Puissances du " +
                "jour (vue Locale). Le contrôle bilan Expert " +
                "de l'Accueil compare le résidu avec et sans " +
                "ce micro pour vérifier s'il est déjà " +
                "compté. Cette intégration est à activer " +
                "explicitement par Titan dans Appareils " +
                "(section Titan en mode local, désactivée " +
                "par défaut) : ne l'activez que si ce " +
                "micro n'est pas déjà remonté par son " +
                "connecteur, sinon doublon. Tant qu'elle " +
                "est désactivée, rien n'est affiché ni " +
                "compté. " +
                "Si une Titan " +
                "signale une alarme en local, elle s'affiche en " +
                "clair sur sa fiche dans Appareils et vous est " +
                "notifiée une fois (réglable dans Réglages → " +
                "Notifications) ; aucune alarme, aucune mention. " +
                "Le cloud Isypower, lui, ne fournit pas de code " +
                "d'erreur : seul l'état en ligne/hors ligne y " +
                "est connu.",
        )
        GuideCard(
            "Enphase (local)",
            "Appareils → Ajouter un appareil → Enphase — Envoy / " +
                "IQ Gateway (local) : détectez la passerelle sur " +
                "votre Wi-Fi ou saisissez son adresse IP. " +
                "Firmware 7 et plus : saisissez votre login et " +
                "mot de passe Enlighten, l'application obtient " +
                "le jeton d'accès local auprès d'Enphase, le " +
                "conserve chiffré et le renouvelle " +
                "automatiquement ; ou collez un jeton généré " +
                "sur entrez.enphaseenergy.com (compte avec " +
                "double authentification, validité environ " +
                "1 an). Lecture seule, relecture locale toutes " +
                "les ~30 s : puissance des micro-onduleurs, " +
                "détail par micro-onduleur quand la passerelle " +
                "l'autorise, énergie du jour lue dans la " +
                "passerelle si une pince de production est " +
                "installée, sinon calculée par delta d'index " +
                "et libellée comme telle. Consommation et " +
                "réseau mesurés par les pinces CT sont affichés " +
                "à titre d'information, sans remplacer votre " +
                "compteur qui fait foi. Rôle dans les totaux " +
                "comme les autres sources PV : affichage seul " +
                "par défaut. Le cloud Enphase n'est pas " +
                "implémenté : l'API Enlighten v4 exige un " +
                "compte développeur, des clés personnelles, " +
                "une autorisation OAuth et limite le plan " +
                "gratuit à 1 000 appels par mois (environ 1 " +
                "par heure) ; aucun accès par simple login/mot " +
                "de passe n'existe côté cloud.",
        )
        GuideCard(
            "Sans compte Isypower",
            "Au premier lancement, « Utiliser sans compte " +
                "Isypower » fait fonctionner l'application avec " +
                "vos seuls équipements connectés : micro-onduleurs " +
                "Deye (local ou cloud Solarman), Hoymiles " +
                "OpenDTU, Hoymiles WiFi officiel et Enphase local pour la " +
                "production, compteur Shelly ou " +
                "Solarman MR1 pour le réseau et la maison " +
                "(recalculée par le bilan), batteries Titan en " +
                "mode local. Ajoutez la première source dans " +
                "Appareils → Ajouter un appareil. Sans compte : " +
                "pas de borne, pas de contrôles, pas d'énergies " +
                "mois/année du cloud, pas de Live cloud — les " +
                "sources locales se relisent déjà en continu. " +
                "Ajoutez un compte Isypower plus tard depuis les " +
                "Réglages (ou Appareils) : vos sources, " +
                "emplacements, renommages, compteur qui fait foi " +
                "et historique sont conservés, et le comportement " +
                "avec compte redevient exactement le même. Le " +
                "retrait du compte est symétrique. Indevolt " +
                "figure « à venir » dans Ajouter un appareil : " +
                "les Titan, même famille, sont déjà lisibles en " +
                "mode local.",
        )
        if (BuildConfig.TESTER_UPDATES) {
            GuideCard(
                "Mises à jour testeurs",
                "Cette version testeurs vérifie, au lancement et " +
                    "à chaque retour dans l'application, puis toutes " +
                    "les 5 minutes tant qu'elle reste ouverte, si une " +
                    "version plus " +
                    "récente est déposée dans le dossier download " +
                    "du GitHub du développeur " +
                    "(MarcoCMG/IsyCloudBuddy). Si oui, une " +
                    "proposition s'affiche en haut de l'écran : " +
                    "rien n'est téléchargé ni installé sans votre " +
                    "appui, « Plus tard » masque la proposition " +
                    "24 heures. Le téléchargement se fait à la " +
                    "demande, avec progression et annulation ; si " +
                    "un fichier .sha256 compagnon est déposé, " +
                    "l'empreinte est vérifiée avant installation. " +
                    "L'installation passe par l'installeur Android " +
                    "standard, par-dessus l'actuelle, données et " +
                    "identifiants conservés ; Android peut vous " +
                    "demander d'autoriser l'installation depuis " +
                    "cette source, autorisation retirable à tout " +
                    "moment. Une pastille discrète accolée à " +
                    "la version, en haut à gauche, signale une " +
                    "mise à jour connue même après « Plus " +
                    "tard » : cyan si elle reste à télécharger, " +
                    "verte si elle est prête à installer ; " +
                    "touchez le titre pour arriver ici. " +
                    "Première carte de ce guide : " +
                    "désactiver la vérification automatique ou " +
                    "vérifier à la demande. La vérification ne " +
                    "contacte que GitHub, sans identifiant. La " +
                    "version du Play Store ne contient pas cette " +
                    "fonction : ses mises à jour passent par le " +
                    "Play Store.",
            )
        }
        GuideChapter("4 · À propos")
        GuideCard(
            "Vie privée",
            "Vos identifiants sont stockés chiffrés sur votre téléphone (Android " +
                "Keystore) et transmis uniquement aux services que vous " +
                "configurez : cloud Isypower, cloud Solarman si vous " +
                "ajoutez une source Deye cloud, serveurs Enphase " +
                "uniquement pour obtenir le jeton local si vous " +
                "ajoutez une passerelle Enphase par login, logger " +
                "Solarman, boîtier OpenDTU ou passerelle Enphase " +
                "sur votre " +
                "réseau local si vous en ajoutez un. Si vous " +
                "activez Tempo ou la prévision, seuls la date (couleur Tempo) ou " +
                "votre ville (Open-Meteo) partent vers ces services publics, " +
                "sans identifiant. Le diagnostic copiable ne contient ni " +
                "identifiant, ni jeton, ni numéro de série, ni adresse IP, ni nom Wi-Fi.",
        )
        GuideCard(
            "Limites honnêtes",
            "Le cloud Solarman exige des clés personnelles " +
                "(appId/appSecret, mode Expert) en plus du " +
                "login : aucun flux login/mot de passe seul " +
                "documenté n'existe. Enphase Cloud, Indevolt, " +
                "les micro-onduleurs, le " +
                "Smart Meter et la borne Isypower en local " +
                "figurent " +
                "« à venir » dans Ajouter un appareil, sans " +
                "faux écran. Les " +
                "sources locales (Deye local, OpenDTU, Hoymiles WiFi " +
                "officiel, Enphase " +
                "local, Shelly " +
                "local, MR1, Titan local, routeur F1ATB) ne " +
                "répondent que sur " +
                "le Wi-Fi maison : en 5G, repli cloud quand il " +
                "existe, sinon « figé » signalé, jamais de " +
                "valeur inventée. Le cloud n'expose ni " +
                "l'énergie de session de la borne ni le " +
                "branchement du véhicule. L'énergie des " +
                "panneaux Titan n'est pas ventilée par période. " +
                "Les photos se recadrent au centre, sans " +
                "pan/zoom pour l'instant. L'export CSV couvre " +
                "la période courante.",
        )
        GuideCard(
            "À propos et crédits",
            "IsyCloudBuddy ${BuildConfig.VERSION_NAME}, par SOS82 " +
                "(Smart Energy & Automation), licence MIT. " +
                "Un grand merci à Khirale, Matthieu et Stefan pour tout le " +
                "travail communautaire effectué ensemble, et à Tim de " +
                "MaterFrance pour son aide. " +
                "Connecteurs micro-onduleurs d'après la documentation " +
                "officielle Solarman et OpenDTU ; connexion locale " +
                "Solarman/Deye d'après ha-solarman de David Rapan et " +
                "pysolarmanv5 de Jonathan McCrohan (MIT), et " +
                "hoymiles-wifi et ha-hoymiles-wifi de suaveolent (MIT), " +
                "compteur MR1-D5-W d'après " +
                "l'intégration de Khirale (MIT), mode local Titan " +
                "d'après l'intégration izypower_titan de Khirale " +
                "(MIT), compteur Shelly " +
                "d'après la documentation officielle Shelly, " +
                "routeur F1ATB d'après l'intégration Home " +
                "Assistant de WillSpecIm (MIT) et l'API locale " +
                "du firmware F1ATB, passerelle Enphase " +
                "d'après le principe de " +
                "l'intégration Home Assistant enphase_envoy et " +
                "de la bibliothèque pyenphase, aucun code " +
                "repris. " +
                "Application indépendante, sans affiliation avec " +
                "MaterFrance, Isypower, Deye, Solarman, Hoymiles, " +
                "Shelly, Enphase ni F1ATB.",
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun GuideChapter(title: String) {
    Spacer(Modifier.height(10.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = IsyColors.Accent,
    )
}

@Composable
private fun GuideCard(title: String, body: String) {
    var expanded by remember(title) { mutableStateOf(false) }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (expanded) "▾" else "▸",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.Accent,
            )
        }
        if (expanded) {
            // Paragraphes aérés (v0.3.61-dev) : plus de texte
            // ramassé en un bloc, étapes et paragraphes respirent.
            fr.sos82.isycloudbuddy.domain.guideParagraphs(body)
                .forEach { paragraph ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        paragraph,
                        style = MaterialTheme.typography.bodyMedium
                            .copy(lineHeight = 23.sp),
                        color = IsyColors.TextSecondary,
                    )
                }
        }
    }
}

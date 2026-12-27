package com.softwaremchaves.entraesai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.sync.SyncEngine
import com.softwaremchaves.entraesai.data.sync.SyncScheduler
import com.softwaremchaves.entraesai.ui.add.AddScreen
import com.softwaremchaves.entraesai.ui.add.AddViewModel
import com.softwaremchaves.entraesai.ui.business.BusinessMonthScreen
import com.softwaremchaves.entraesai.ui.business.BusinessMonthViewModel
import com.softwaremchaves.entraesai.ui.business.BusinessPlanScreen
import com.softwaremchaves.entraesai.ui.business.BusinessPlanViewModel
import com.softwaremchaves.entraesai.ui.business.BusinessProjectionScreen
import com.softwaremchaves.entraesai.ui.business.BusinessProjectionViewModel
import com.softwaremchaves.entraesai.ui.business.ProfilesCard
import com.softwaremchaves.entraesai.ui.business.WithdrawalScreen
import com.softwaremchaves.entraesai.ui.business.WithdrawalViewModel
import com.softwaremchaves.entraesai.ui.components.AppIcons
import com.softwaremchaves.entraesai.ui.components.Pill
import com.softwaremchaves.entraesai.ui.components.Tone
import com.softwaremchaves.entraesai.ui.month.MonthScreen
import com.softwaremchaves.entraesai.ui.month.MonthViewModel
import com.softwaremchaves.entraesai.ui.plan.BackupViewModel
import com.softwaremchaves.entraesai.ui.plan.PlanScreen
import com.softwaremchaves.entraesai.ui.plan.PlanViewModel
import com.softwaremchaves.entraesai.ui.plan.SharingSection
import com.softwaremchaves.entraesai.ui.projection.ProjectionScreen
import com.softwaremchaves.entraesai.ui.projection.ProjectionViewModel
import com.softwaremchaves.entraesai.ui.sync.ConflictsScreen
import com.softwaremchaves.entraesai.ui.sync.ConflictsViewModel
import com.softwaremchaves.entraesai.ui.sync.SharingScreen
import com.softwaremchaves.entraesai.ui.sync.SharingViewModel
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.Serializable

// Rotas tipadas do Navigation Compose: cada aba é um objeto serializável.
@Serializable object MonthRoute
/** [installment] abre direto em "Parcelado" (link da tela Mês). */
@Serializable data class AddRoute(val installment: Boolean = false)
@Serializable object ProjectionRoute
@Serializable object PlanRoute
@Serializable object SharingRoute
@Serializable object ConflictsRoute

/** [alsoRoutes]: telas abertas a partir da aba, que mantêm a aba destacada. */
private data class Tab(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val icon: ImageVector,
    val alsoRoutes: List<KClass<*>> = emptyList(),
)

private val TABS = listOf(
    Tab(MonthRoute, MonthRoute::class, "Mês", AppIcons.Month, listOf(ConflictsRoute::class)),
    Tab(AddRoute(), AddRoute::class, "Lançar", AppIcons.Add),
    Tab(ProjectionRoute, ProjectionRoute::class, "Projeção", AppIcons.Projection),
    Tab(PlanRoute, PlanRoute::class, "Plano", AppIcons.Plan, listOf(SharingRoute::class)),
)

@Composable
fun AppShell(
    repository: BudgetRepository,
    businessRepository: BusinessRepository,
    prefs: UiPrefs,
    syncEngine: SyncEngine,
    syncScheduler: SyncScheduler,
) {
    val c = AppTheme.colors
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    // Criado no nível da Activity: o mês selecionado é o mesmo em todas as abas.
    val shell = viewModel { ShellViewModel(repository, businessRepository, prefs) }
    val header by shell.header.collectAsStateWithLifecycle()
    val businessEnabled by shell.businessEnabled.collectAsStateWithLifecycle()
    val showBusiness by shell.showBusiness.collectAsStateWithLifecycle()
    val selectedMonth = shell.personalMonth.filterNotNull()
    val businessMonth = shell.businessMonth.filterNotNull()
    val profiles = @Composable { ProfilesCard(businessEnabled, shell::setBusinessEnabled) }
    val planBadge by shell.planBadge.collectAsStateWithLifecycle()
    // Compartilhamento: no nível da Activity, para o código de recuperação não se perder ao navegar entre as telas.
    val sharing = viewModel { SharingViewModel(syncEngine, syncScheduler) }

    fun go(route: Any) = nav.navigate(route) {
        // Comportamento padrão de abas: não empilha telas e guarda o estado de cada aba.
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            MonthHeader(
                header,
                business = showBusiness.takeIf { businessEnabled },
                onSelectBusiness = shell::selectBusiness,
                onPrevious = shell::previous,
                onNext = shell::next,
            )
        },
        bottomBar = {
            Column(Modifier.background(c.surface).windowInsetsPadding(WindowInsets.navigationBars)) {
                HorizontalDivider(color = c.line, thickness = 1.dp)
                Row(Modifier.fillMaxWidth().height(62.dp)) {
                    TABS.forEach { tab ->
                        val current = (listOf(tab.routeClass) + tab.alsoRoutes).any { entry?.destination?.hasRoute(it) == true }
                        val color = if (current) c.accent else c.muted
                        Column(
                            Modifier.weight(1f).height(62.dp)
                                .clickable(role = Role.Tab) { go(tab.route) }
                                .semantics { selected = current },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        ) {
                            Box {
                                Icon(tab.icon, null, Modifier.size(22.dp), tint = color)
                                if (tab.route == PlanRoute && planBadge) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(c.bad)
                                            .semantics { contentDescription = "Propostas pendentes" },
                                    )
                                }
                            }
                            Text(tab.label, fontSize = 12.sp, color = color, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        },
    ) { padding ->
        val content = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding(),
            bottom = padding.calculateBottomPadding() + 24.dp,
        )
        NavHost(nav, startDestination = MonthRoute) {
            composable<MonthRoute> {
                // Cada perfil tem as próprias ViewModels (tipos diferentes), então os estados não se misturam.
                if (showBusiness) {
                    val conflictCount by shell.conflictCount.collectAsStateWithLifecycle()
                    BusinessMonthScreen(
                        viewModel { BusinessMonthViewModel(businessRepository, businessMonth) },
                        conflictCount,
                        onGoToPlan = { go(PlanRoute) },
                        onOpenConflicts = { nav.navigate(ConflictsRoute) { launchSingleTop = true } },
                        contentPadding = content,
                    )
                } else {
                    MonthScreen(
                        viewModel { MonthViewModel(repository, prefs, selectedMonth) },
                        onAddInstallment = { go(AddRoute(installment = true)) },
                        onGoToPlan = { go(PlanRoute) },
                        onOpenConflicts = { nav.navigate(ConflictsRoute) { launchSingleTop = true } },
                        contentPadding = content,
                    )
                }
            }
            composable<AddRoute> { entry ->
                if (showBusiness) {
                    WithdrawalScreen(viewModel { WithdrawalViewModel(businessRepository, businessMonth) }, content)
                } else {
                    AddScreen(viewModel { AddViewModel(repository, selectedMonth) }, entry.toRoute<AddRoute>().installment, content)
                }
            }
            composable<ProjectionRoute> {
                if (showBusiness) {
                    BusinessProjectionScreen(viewModel { BusinessProjectionViewModel(businessRepository) }, content)
                } else {
                    ProjectionScreen(viewModel { ProjectionViewModel(repository) }, onGoToPlan = { go(PlanRoute) }, contentPadding = content)
                }
            }
            composable<PlanRoute> {
                val backup = viewModel { BackupViewModel(repository) }
                val plan = viewModel { PlanViewModel(repository, selectedMonth) }
                val openSharing = { nav.navigate(SharingRoute) { launchSingleTop = true } }
                if (showBusiness) {
                    BusinessPlanScreen(
                        viewModel { BusinessPlanViewModel(businessRepository, businessMonth) },
                        backup,
                        profiles,
                        sharing = { SharingSection(plan, sharing, openSharing) },
                        contentPadding = content,
                    )
                } else {
                    PlanScreen(
                        plan,
                        backup,
                        profiles,
                        sharing,
                        onOpenSharing = openSharing,
                        contentPadding = content,
                    )
                }
            }
            composable<SharingRoute> {
                SharingScreen(sharing, viewModel { BackupViewModel(repository) }, onBack = { nav.popBackStack() }, contentPadding = content)
            }
            composable<ConflictsRoute> {
                ConflictsScreen(viewModel { ConflictsViewModel(repository) }, onBack = { nav.popBackStack() }, contentPadding = content)
            }
        }
    }
}

/** Cabeçalho: ‹ mês › com o período embaixo e, com a PJ ligada, o seletor PF | PJ ([business] nulo = desligada). */
@Composable
private fun MonthHeader(
    header: ShellViewModel.Header?,
    business: Boolean?,
    onSelectBusiness: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.bg).windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArrowButton(AppIcons.Chevron, 90f, "Mês anterior", enabled = header?.hasPrevious == true, onClick = onPrevious)
        Column(Modifier.weight(1f)) {
            Text(header?.let { monthTitle(it.month) } ?: "Entra&Sai", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            header?.let {
                // Com o seletor de perfil não sobra espaço para a pílula: a situação vai na linha do período.
                val status = if (business == null) "" else if (it.isOpen) " · aberto" else " · fechado"
                Text("${dayMonth(it.period.start)} a ${dayMonth(it.period.end)}$status", fontSize = 13.sp, color = if (it.isOpen) c.muted else c.warn)
            }
        }
        if (header?.hasNext == true) ArrowButton(AppIcons.Chevron, -90f, "Próximo mês", enabled = true, onClick = onNext)
        if (business != null) {
            ProfileSwitch(business, onSelectBusiness)
        } else {
            header?.let { if (it.isOpen) Pill("Mês aberto") else Pill("Mês fechado", Tone.WARN) }
        }
    }
}

@Composable
private fun ProfileSwitch(business: Boolean, onSelect: (Boolean) -> Unit) {
    val c = AppTheme.colors
    val shape = RoundedCornerShape(999.dp)
    Row(Modifier.clip(shape).background(c.surface).border(1.dp, c.line, shape)) {
        listOf(false to "PF", true to "PJ").forEach { (value, label) ->
            val on = value == business
            Box(
                Modifier.size(48.dp, 44.dp).background(if (on) c.accent else c.surface)
                    .selectable(on, role = Role.Tab) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) c.onAccent else c.ink, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun ArrowButton(icon: ImageVector, rotation: Float, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = AppTheme.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = label) { onClick() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp).rotate(rotation), tint = if (enabled) c.ink else c.line)
    }
}

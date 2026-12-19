package com.nordinary.hush.ui.alarms

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.ext.startAppDetailsSettingsActivity
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.TextInputDialog
import com.nordinary.hush.ui.components.TimeDialog
import com.nordinary.hush.ui.presets.PresetPickerSheet
import com.nordinary.hush.ui.theme.glassOr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar

/**
 * The alarms as cards ordered by time of day. A card expands to its label, repeat days, preset, vibration and delete;
 * [focusedAlarmId] expands and scrolls to that alarm.
 */
@Composable
fun AlarmsTab(
  focusedAlarmId: Int?,
  contentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  viewModel: AlarmsViewModel = hiltViewModel(),
) {
  val alarms by viewModel.alarms.collectAsStateWithLifecycle()
  val presets by viewModel.presets.collectAsStateWithLifecycle()
  val expandedId by viewModel.expandedAlarmId.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val resources = LocalResources.current
  val snackbar = LocalSnackbarHostState.current
  val scope = rememberCoroutineScope()
  val listState = rememberLazyListState()
  val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
  val now = rememberMinuteTicker()
  var showRationale by rememberSaveable { mutableStateOf(false) }
  var pickingTimeFor by rememberSaveable { mutableStateOf<Int?>(null) }
  var editingLabelOf by rememberSaveable { mutableStateOf<Int?>(null) }
  var pickingPresetOf by rememberSaveable { mutableStateOf<Int?>(null) }

  val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) {
      pickingTimeFor = NEW_ALARM
      return@rememberLauncherForActivityResult
    }

    scope.launch {
      val result = snackbar.showSnackbar(
        message = resources.getString(R.string.alarm_post_notifications_permission_denied),
        actionLabel = resources.getString(R.string.settings),
        duration = SnackbarDuration.Long,
      )

      if (result == SnackbarResult.ActionPerformed) context.startAppDetailsSettingsActivity()
    }
  }

  fun addAlarm() {
    when {
      !viewModel.canScheduleAlarms() -> showRationale = true

      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED -> requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)

      else -> pickingTimeFor = NEW_ALARM
    }
  }

  fun delete(alarm: Alarm) {
    viewModel.delete(alarm)
    scope.launch {
      val result = snackbar.showSnackbar(
        message = resources.getString(R.string.alarm_deleted),
        actionLabel = resources.getString(R.string.undo),
        duration = SnackbarDuration.Short,
      )

      if (result == SnackbarResult.ActionPerformed) viewModel.save(alarm)
    }
  }

  val loaded = alarms ?: return
  LaunchedEffect(focusedAlarmId, loaded.isNotEmpty()) {
    val index = loaded.indexOfFirst { it.id == focusedAlarmId }
    if (index < 0) return@LaunchedEffect
    viewModel.setExpanded(focusedAlarmId)
    listState.animateScrollToItem(index)
  }

  Box(modifier.fillMaxSize()) {
    if (loaded.isEmpty()) {
      EmptyAlarms(Modifier.padding(contentPadding))
    }

    LazyColumn(
      state = listState,
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = contentPadding.calculateTopPadding() + 8.dp,
        bottom = contentPadding.calculateBottomPadding() + 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.fillMaxSize(),
    ) {
      items(loaded, key = { it.id }) { alarm ->
        AlarmCard(
          alarm = alarm,
          expanded = alarm.id == expandedId,
          nowMillis = now,
          onExpandedChange = { viewModel.setExpanded(if (it) alarm.id else null) },
          onEnabledChange = { enabled ->
            if (enabled && !viewModel.canScheduleAlarms()) {
              showRationale = true
            } else {
              viewModel.save(alarm.copy(isEnabled = enabled, snoozedUntilMillis = null))
            }
          },
          onChange = viewModel::save,
          onTimeClick = { pickingTimeFor = alarm.id },
          onLabelClick = { editingLabelOf = alarm.id },
          onPresetClick = { pickingPresetOf = alarm.id },
          onDelete = { delete(alarm) },
        )
      }
    }

    val addAlarmLabel = stringResource(R.string.add_alarm)
    ExtendedFloatingActionButton(
      onClick = ::addAlarm,
      expanded = fabExpanded,
      icon = { Icon(painterResource(R.drawable.sym_add), contentDescription = null) },
      text = { Text(addAlarmLabel) },
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .semantics { contentDescription = addAlarmLabel }
        .padding(end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
    )
  }

  pickingTimeFor?.let { id ->
    val alarm = loaded.find { it.id == id }
    TimeDialog(
      title = stringResource(if (alarm == null) R.string.add_alarm else R.string.alarm_time),
      minuteOfDay = alarm?.minuteOfDay ?: currentMinuteOfDay(),
      is24Hour = DateFormat.is24HourFormat(context),
      onConfirm = { minuteOfDay ->
        if (alarm == null) {
          viewModel.create(minuteOfDay)
        } else {
          val enabled = alarm.isEnabled || viewModel.canScheduleAlarms()
          viewModel.save(alarm.copy(minuteOfDay = minuteOfDay, isEnabled = enabled))
        }
      },
      onDismiss = { pickingTimeFor = null },
    )
  }

  editingLabelOf?.let { id ->
    val alarm = loaded.find { it.id == id } ?: return@let
    TextInputDialog(
      title = stringResource(R.string.edit_label),
      label = stringResource(R.string.add_label),
      initial = alarm.label ?: "",
      confirmLabel = stringResource(R.string.save),
      allowBlank = true,
      onConfirm = { viewModel.save(alarm.copy(label = it.ifBlank { null })) },
      onDismiss = { editingLabelOf = null },
    )
  }

  pickingPresetOf?.let { id ->
    val alarm = loaded.find { it.id == id } ?: return@let
    PresetPickerSheet(
      presets = presets,
      selectedId = alarm.preset?.id,
      onPick = { viewModel.save(alarm.copy(preset = it)) },
      onDismiss = { pickingPresetOf = null },
    )
  }

  if (showRationale) {
    AlertDialog(
      onDismissRequest = { showRationale = false },
      title = { Text(stringResource(R.string.alarm_permission_rationale_title)) },
      text = { Text(stringResource(R.string.alarm_permission_rationale_description)) },
      confirmButton = {
        TextButton(
          onClick = {
            showRationale = false
            context.startActivity(
              Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)),
            )
          },
        ) { Text(stringResource(R.string.settings)) }
      },
      dismissButton = { TextButton(onClick = { showRationale = false }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}

@Composable
private fun AlarmCard(
  alarm: Alarm,
  expanded: Boolean,
  nowMillis: Long,
  onExpandedChange: (Boolean) -> Unit,
  onEnabledChange: (Boolean) -> Unit,
  onChange: (Alarm) -> Unit,
  onTimeClick: () -> Unit,
  onLabelClick: () -> Unit,
  onPresetClick: () -> Unit,
  onDelete: () -> Unit,
) {
  val context = LocalContext.current
  val chevronRotation by animateFloatAsState(if (expanded) 180F else 0F, label = "chevron")
  val time = DateUtils.formatDateTime(context, alarm.timeOfDayMillis(), DateUtils.FORMAT_SHOW_TIME)
  val colors = MaterialTheme.colorScheme
  val snoozedUntil = alarm.snoozedUntilMillis?.takeIf { it > nowMillis }
  val isOn = alarm.isEnabled || snoozedUntil != null
  val nextRing = when {
    snoozedUntil != null -> stringResource(
      R.string.alarm_snoozed_until,
      DateUtils.formatDateTime(context, snoozedUntil, DateUtils.FORMAT_SHOW_TIME),
    )

    alarm.isEnabled -> DateUtils.getRelativeTimeSpanString(
      alarm.getTriggerTimeMillis(nowMillis),
      nowMillis,
      DateUtils.MINUTE_IN_MILLIS,
      DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY,
    ).toString()

    else -> stringResource(R.string.not_scheduled)
  }

  Card(
    onClick = { onExpandedChange(!expanded) },
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = glassOr(MaterialTheme.colorScheme.surfaceContainerHigh)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1F)) {
          AnimatedVisibility(visible = alarm.label != null && !expanded) {
            Text(alarm.label.orEmpty(), style = MaterialTheme.typography.titleSmall)
          }
          Text(
            text = time,
            style = MaterialTheme.typography.displayMedium,
            color = if (isOn) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier.clickable(onClick = onTimeClick),
          )

          Text(
            text = scheduleSummary(alarm.weeklySchedule) + " · " + nextRing,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          val switchLabel = stringResource(R.string.alarm_switch, time)
          Switch(
            checked = isOn,
            onCheckedChange = onEnabledChange,
            modifier = Modifier.semantics { contentDescription = switchLabel },
          )
          Icon(
            painterResource(R.drawable.sym_expand_more),
            contentDescription = stringResource(if (expanded) R.string.hide_details else R.string.show_details),
            modifier = Modifier.padding(top = 8.dp).rotate(chevronRotation),
          )
        }
      }

      AnimatedVisibility(visible = expanded) {
        Column(Modifier.padding(top = 12.dp)) {
          WeekdayToggles(alarm.weeklySchedule) { onChange(alarm.copy(weeklySchedule = it, isEnabled = isOn)) }
          val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
          ListItem(
            overlineContent = { Text(stringResource(R.string.edit_label)) },
            leadingContent = { Icon(painterResource(R.drawable.sym_label), contentDescription = null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onLabelClick),
          ) { Text(alarm.label ?: stringResource(R.string.add_label)) }

          ListItem(
            overlineContent = { Text(stringResource(R.string.preset)) },
            leadingContent = { Icon(painterResource(R.drawable.sym_library_music), contentDescription = null) },
            colors = itemColors,
            modifier = Modifier.clickable(onClick = onPresetClick),
          ) { Text(alarm.preset?.name ?: stringResource(R.string.random_preset)) }

          ListItem(
            leadingContent = { Icon(painterResource(R.drawable.sym_vibration), contentDescription = null) },
            trailingContent = { Switch(checked = alarm.vibrate, onCheckedChange = null) },
            colors = itemColors,
            modifier = Modifier.clickable { onChange(alarm.copy(vibrate = !alarm.vibrate)) },
          ) { Text(stringResource(R.string.vibrate)) }

          ListItem(
            leadingContent = { Icon(painterResource(R.drawable.sym_delete), contentDescription = null) },
            colors = ListItemDefaults.colors(
              containerColor = Color.Transparent,
              headlineColor = colors.error,
              leadingIconColor = colors.error,
            ),
            modifier = Modifier.clickable(onClick = onDelete),
          ) { Text(stringResource(R.string.delete)) }
        }
      }
    }
  }
}

/**
 * One toggle per weekday, starting on the locale's first day of the week. Bit n of [schedule] is the [Calendar] day
 * n + 1.
 */
@Composable
private fun WeekdayToggles(schedule: Int, onChange: (Int) -> Unit) {
  val locale = LocalConfiguration.current.locales[0]
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    weekDays(Calendar.getInstance(locale).firstDayOfWeek).forEach { day ->
      val mask = 1 shl (day - 1)
      val dayOfWeek = calendarDayOfWeek(day)
      val name = dayOfWeek.getDisplayName(TextStyle.FULL, locale)
      IconToggleButton(
        checked = schedule and mask != 0,
        onCheckedChange = { onChange(if (it) schedule or mask else schedule and mask.inv()) },
        colors = IconButtonDefaults.filledIconToggleButtonColors(),
        modifier = Modifier.semantics { contentDescription = name },
      ) {
        Text(dayOfWeek.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelLarge)
      }
    }
  }
}

@Composable
private fun scheduleSummary(schedule: Int): String {
  val locale = LocalConfiguration.current.locales[0]
  return when (schedule) {
    0 -> stringResource(R.string.alarm_once)

    EVERY_DAY -> stringResource(R.string.alarm_every_day)

    else -> weekDays(Calendar.getInstance(locale).firstDayOfWeek)
      .filter { schedule and (1 shl (it - 1)) != 0 }
      .joinToString(", ") { calendarDayOfWeek(it).getDisplayName(TextStyle.SHORT, locale) }
  }
}

@Composable
private fun EmptyAlarms(modifier: Modifier = Modifier) {
  Column(
    modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      painterResource(R.drawable.sym_alarm),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(48.dp),
    )

    Text(
      text = stringResource(R.string.no_alarms),
      style = MaterialTheme.typography.titleLarge,
      modifier = Modifier.padding(top = 16.dp),
    )

    Text(
      text = stringResource(R.string.alarms_empty),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(top = 8.dp),
    )
  }
}

/**
 * The current time in milliseconds, updated at the start of every minute.
 */
@Composable
private fun rememberMinuteTicker(): Long {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(Unit) {
    while (true) {
      delay(MINUTE_MILLIS - now % MINUTE_MILLIS)
      now = System.currentTimeMillis()
    }
  }

  return now
}

private fun Alarm.timeOfDayMillis(): Long {
  return Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
    set(Calendar.MINUTE, minuteOfDay % 60)
  }.timeInMillis
}

private fun currentMinuteOfDay(): Int {
  val calendar = Calendar.getInstance()
  return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
}

/**
 * The seven [Calendar] days of a week that starts on [firstDay].
 */
private fun weekDays(firstDay: Int): List<Int> = (0 until 7).map { (firstDay - 1 + it) % 7 + 1 }

/**
 * The [DayOfWeek] of a [Calendar] day, where [Calendar.SUNDAY] is 1.
 */
private fun calendarDayOfWeek(day: Int): DayOfWeek = DayOfWeek.of((day + 5) % 7 + 1)

private const val NEW_ALARM = -1
private const val EVERY_DAY = 0b1111111
private const val MINUTE_MILLIS = 60_000L

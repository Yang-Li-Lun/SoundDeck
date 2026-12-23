package dev.sounddeck.ui

import android.content.Context
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sounddeck.protocol.SonyEvent

internal const val MANUAL_EQ_PRESET = 0xa0
private const val PROFILE_LIMIT = 5

internal data class ManualProfile(val slot: Int, val name: String, val bands: List<Int>)

internal class ManualEqProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("manual_eq_profiles", Context.MODE_PRIVATE)
    private var selectedSlot by mutableIntStateOf(prefs.getInt("selected_slot", 0))

    var profiles by mutableStateOf((1..PROFILE_LIMIT).mapNotNull { slot ->
        val name = prefs.getString("name_$slot", null) ?: return@mapNotNull null
        val bands = prefs.getString("bands_$slot", null)?.split(",")?.map { it.toIntOrNull() ?: -1 }
        if (bands?.size == 6 && bands.all { it in 0..20 }) ManualProfile(slot, name, bands) else null
    })
        private set
    var applying by mutableStateOf<ManualProfile?>(null)

    fun activeProfile(bands: List<Int>?) = profiles.firstOrNull { it.slot == selectedSlot && it.bands == bands }

    fun select(profile: ManualProfile) {
        selectedSlot = profile.slot
        prefs.edit().putInt("selected_slot", selectedSlot).apply()
    }

    fun save(profile: ManualProfile, select: Boolean = false) {
        val edit = prefs.edit().putString("name_${profile.slot}", profile.name)
            .putString("bands_${profile.slot}", profile.bands.joinToString(","))
        if (select) edit.putInt("selected_slot", profile.slot)
        edit.apply()
        profiles = (profiles.filterNot { it.slot == profile.slot } + profile).sortedBy { it.slot }
        if (select) selectedSlot = profile.slot
    }

    fun remove(slot: Int) {
        val edit = prefs.edit().remove("name_$slot").remove("bands_$slot")
        if (selectedSlot == slot) {
            edit.remove("selected_slot")
            selectedSlot = 0
        }
        edit.apply()
        profiles = profiles.filterNot { it.slot == slot }
    }
}

@Composable internal fun rememberManualEqProfiles(eq: SonyEvent.Equalizer?, busy: Boolean): ManualEqProfileStore {
    val context = LocalContext.current
    val store = remember(context) { ManualEqProfileStore(context) }
    val applying = store.applying
    LaunchedEffect(applying, eq, busy) {
        if (applying != null && !busy) {
            if (eq?.preset == MANUAL_EQ_PRESET && eq.bands == applying.bands) store.select(applying)
            store.applying = null
        }
    }
    return store
}

@Composable internal fun ManualEqProfiles(
    store: ManualEqProfileStore,
    active: ManualProfile?,
    bands: List<Int>,
    enabled: Boolean,
    available: Boolean,
    applyProfile: (ManualProfile) -> Unit,
) {
    val profiles = store.profiles
    var open by rememberSaveable { mutableStateOf(false) }
    var slot by rememberSaveable { mutableStateOf<Int?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf(false) }

    fun edit(index: Int, initialName: String) {
        slot = index
        name = initialName
        deleting = false
    }

    OutlinedButton(onClick = {
        slot = null
        open = true
    }, enabled = enabled, colors = settingButtonColors(locked = available && !enabled),
        border = ButtonDefaults.outlinedButtonBorder(enabled = available),
        modifier = Modifier.fillMaxWidth().testTag("manual_eq_profiles")) {
        Text(active?.name ?: "選擇方案", Modifier.valueChange(active?.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (!enabled) {
        LaunchedEffect(Unit) { open = false }
        return
    }
    if (!open) return

    val index = slot
    val existing = profiles.firstOrNull { it.slot == index }
    if (index == null) {
        AlertDialog(modifier = Modifier.dialogEntrance(), onDismissRequest = { open = false }, title = { Text("手動方案") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    profiles.forEach { profile ->
                        val selected = profile.slot == active?.slot
                        Box(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .semantics { this.selected = selected }
                                .combinedClickable(
                                    role = Role.Button,
                                    onClickLabel = "套用方案",
                                    onLongClickLabel = "重新命名",
                                    onClick = {
                                        open = false
                                        applyProfile(profile)
                                    },
                                    onLongClick = { edit(profile.slot, profile.name) },
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(profile.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (profiles.isEmpty()) Text("將目前的 EQ 設定儲存為第一個方案。")
                }
            },
            confirmButton = {
                TextButton(enabled = profiles.size < PROFILE_LIMIT, onClick = {
                    val free = (1..PROFILE_LIMIT).first { n -> profiles.none { it.slot == n } }
                    edit(free, "")
                }) { Text("新增方案") }
            })
    } else if (deleting && existing != null) {
        AlertDialog(modifier = Modifier.dialogEntrance(), onDismissRequest = { deleting = false }, title = { Text("刪除「${existing.name}」？") },
            confirmButton = { TextButton(onClick = {
                store.remove(index)
                slot = null
            }) { Text("刪除") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    } else {
        AlertDialog(modifier = Modifier.dialogEntrance(), onDismissRequest = { slot = null }, title = { Text(if (existing == null) "儲存目前 EQ" else "重新命名") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, label = { Text("方案名稱") }, singleLine = true)
                    if (existing != null) TextButton(onClick = { deleting = true }) { Text("刪除方案") }
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                if (existing == null) {
                    store.save(ManualProfile(index, name.trim(), bands), select = true)
                    open = false
                } else {
                    store.save(existing.copy(name = name.trim()))
                }
                slot = null
            }) { Text("儲存") } },
            dismissButton = { TextButton(onClick = { slot = null }) { Text("取消") } })
    }
}

package com.eumeter.app.ui.screens.docs

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TutorialViewModel @Inject constructor(
    private val settings: SettingsDataStore,
    private val runner: com.eumeter.app.domain.usecase.BackupRunner,
) : ViewModel() {
    fun markSeen() {
        viewModelScope.launch { settings.setTutorialSeen(true) }
    }

    /** Null until a record folder is chosen — drives the last page's state. */
    val storageFolderUri = settings.storageFolderUri

    fun setStorageFolder(uri: String) {
        viewModelScope.launch {
            settings.setStorageFolderUri(uri)
            // a folder that already holds a record is read at once
            runner.start("folder-chosen", queueIfBusy = true)
        }
    }
}

private data class TutorialPage(val title: String, val paragraphs: List<String>)

/**
 * The tour's pages. The eusync page — and every mention of eusync on the
 * folder page — appears only when eusync is installed: local-only use is
 * first-class, and a tour must not tell someone without the companion that
 * all sync "goes through" an app they chose not to have (Jim's rule:
 * eusync is never brought up unprompted).
 */
private fun tourPages(eusyncInstalled: Boolean): List<TutorialPage> = listOfNotNull(
    TutorialPage(
        "eumeter",
        listOf(
            "A place to measure what matters to you — and nothing you didn't choose.",
            "The home screen holds tiles. Each tile is a metric: something about your life you decided to track. What exists, what it's called, how it behaves — all yours.",
            "This tour takes about two minutes. Skip it any time; it's always in Settings.",
        ),
    ),
    TutorialPage(
        "A few gestures",
        listOf(
            "Each tile records in its own way — most with a tap, some with sliders, choices, clocks or buttons. The tile shows you what it offers.",
            "Double-tap any tile to open that metric's data.",
            "Long-press for edit mode: move and resize tiles, combine them, drag to an edge to reach other pages.",
            "Swipe sideways to move between pages. Tap empty space to add something new.",
        ),
    ),
    TutorialPage(
        "Metric types",
        listOf(
            "When you create a metric you pick its shape. Broadly:",
            "Yes / No, Number, and Duration for things you count, measure or time.",
            "Text, Multiple choice, Standing note and To-do list for things you write.",
            "Survey for multi-question check-ins; Alarm for scheduled rings that record how you respond; Room for a separate space with its own tiles and its own record.",
            "Each type opens its own options when you create one — the picker explains as you go.",
        ),
    ),
    TutorialPage(
        "Always within reach",
        listOf(
            "The glowing button at the bottom follows you everywhere.",
            "Hold and release it to log a pulse — a quick reading of the moment. Tap it from any screen to jump back home.",
            "The buttons beside it capture in other ways. Try them when you're curious — everything they take lands in your record, timestamped.",
        ),
    ),
    TutorialPage(
        "Your data stays yours",
        listOf(
            "Everything you record is visible in the log and in each metric's own data view — charts, groupings, periods, all under your control.",
            "Tags and annotations can attach to anything. Deleting marks, never erases.",
            "Point Settings at a backup folder and your record writes there as plain files — merged carefully, never overwritten. \"How data is recorded\" in Settings documents every field.",
        ),
    ),
    if (!eusyncInstalled) null else TutorialPage(
        "Other devices & sharing — eusync",
        listOf(
            "eumeter records; eusync carries. Your record lives in a folder on this phone, and ALL backup and sync — your record between devices, shared rooms between people — go through the eusync companion app. eumeter itself never touches the internet.",
            "Bringing an existing record to this phone? Open eusync, choose “My record is on another device”, and point it at the Drive/server folder your record lives in — it flows down into eumeter’s folder here.",
            "Starting here and adding a computer later? Install eumeter + eusync there, tap \u201CI already use eumeter\u201D, and your record follows you.",
            "Shared rooms — spaces you share with other people — travel through eusync too: one invite code and the room appears, as its own room door on your home screen.",
        ),
    ),
    TutorialPage(
        FOLDER_PAGE_TITLE,
        listOf(
            if (eusyncInstalled)
                "Pick a folder now and everything you record is written there as plain files you can open, copy and keep — and it is what eusync carries to your other devices."
            else "Pick a folder now and everything you record is written there as plain files you can open, copy and keep.",
            if (eusyncInstalled)
                "Without one, eumeter still records perfectly well, but only inside the app: nothing to back up by hand, and nothing for eusync to carry until you choose one in Settings."
            else "Without one, eumeter still records perfectly well, but only inside the app: nothing to back up by hand until you choose one in Settings.",
            "Somewhere ordinary is right — Documents is the usual answer. eumeter makes its own folder inside whatever you pick.",
        ),
    ),
    TutorialPage(
        "That's the tour",
        listOf(
            "Start small — one or two metrics you actually care about. The rest will suggest itself as you go.",
            "Whenever you want this tour again, it's in Settings — right next to \"How data is recorded\".",
        ),
    ),
)

private const val FOLDER_PAGE_TITLE = "Where your record lives"

@Composable
fun TutorialScreen(
    onDone: () -> Unit,
    viewModel: TutorialViewModel = hiltViewModel(),
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val PAGES = androidx.compose.runtime.remember {
        tourPages(runCatching {
            context.packageManager.getPackageInfo("com.eumeter.eusync", 0)
        }.isSuccess)
    }
    /** Index of the page that offers the folder picker. */
    val FOLDER_PAGE = PAGES.indexOfFirst { it.title == FOLDER_PAGE_TITLE }
    val pagerState = rememberPagerState { PAGES.size }
    val scope      = rememberCoroutineScope()
    val finish = {
        viewModel.markSeen()
        onDone()
    }
    // THE FOLDER, ASKED FOR AT THE START RATHER THAN DISCOVERED LATER.
    //
    // It used to be a sentence on a slide ("point Settings at a backup
    // folder"), so it was possible — and common — to record for weeks before
    // ever choosing one, and then find there was no file record to back up or
    // carry (Jim). It is the one decision that changes where everything
    // afterwards goes, so it belongs at the beginning.
    //
    // OFFERED, NOT FORCED: local-only use is first-class, so this page can be
    // walked straight past. What it must not be is invisible.
    val folderUri by viewModel.storageFolderUri.collectAsState(initial = null)
    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            scope.launch {
                // House the record in its own "eumeter" folder inside whatever
                // was picked — the same rule Settings uses, so the two entry
                // points cannot disagree about where a record lives.
                val target = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val picked = androidx.documentfile.provider.DocumentFile
                            .fromTreeUri(context, uri)!!
                        if (picked.name.equals("eumeter", ignoreCase = true)) picked.uri
                        else (picked.findFile("eumeter")?.takeIf { it.isDirectory }
                            ?: picked.createDirectory("eumeter"))?.uri
                    }.getOrNull()
                }
                viewModel.setStorageFolder((target ?: uri).toString())
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        HorizontalPager(
            state    = pagerState,
            modifier = Modifier.weight(1f),
        ) { pageIdx ->
            val page = PAGES[pageIdx]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text  = page.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                page.paragraphs.forEach { p ->
                    Text(
                        text  = p,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (pageIdx == FOLDER_PAGE) {
                    Spacer(Modifier.height(6.dp))
                    FilledTonalButton(onClick = { folderPicker.launch(null) }) {
                        EuLabel(if (folderUri == null) "Choose a folder" else "Choose a different folder")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text  = if (folderUri == null)
                            "You can also do this later in Settings."
                        else "Set — your record writes here from now on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (folderUri == null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Dots
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            repeat(PAGES.size) { i ->
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (i == pagerState.currentPage) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                        ),
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(
            modifier          = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = finish) {
                Text("Skip", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            val last = pagerState.currentPage == PAGES.size - 1
            FilledTonalButton(onClick = {
                if (last) finish()
                else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }) {
                EuLabel(if (last) "Begin" else "Next")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

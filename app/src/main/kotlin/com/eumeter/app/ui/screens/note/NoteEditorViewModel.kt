package com.eumeter.app.ui.screens.note

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.ui.label
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.eumeter.ui.note.NotePage
import com.eumeter.ui.note.buildDoc
import com.eumeter.ui.note.parsePages
import javax.inject.Inject

@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val tagRepository: com.eumeter.app.domain.repository.TagRepository,
    private val settings: com.eumeter.app.data.local.SettingsDataStore,
    private val syncCheck: com.eumeter.app.domain.usecase.SyncCheckUseCase,
    private val quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase,
    private val addWindowUseCase: com.eumeter.app.domain.usecase.AddWindowUseCase,
    private val nameScope: com.eumeter.app.domain.usecase.MetricNameScopeUseCase,
    private val fileNote: com.eumeter.app.domain.usecase.FileNoteUseCase,
    private val looseNotes: com.eumeter.app.domain.usecase.NewLooseNoteUseCase,
    private val archiveNoteUseCase: com.eumeter.app.domain.usecase.ArchiveNoteUseCase,
    ingestBusy: com.eumeter.app.domain.usecase.IngestBusy,
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
    private val metricDao: com.eumeter.app.data.local.dao.MetricDao,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val chips: com.eumeter.app.ui.EntryUndoStore,
) : ViewModel() {

    /** A word after an act, in the family's chip stack (EntryUndoStore.say; docs/FAMILY_UI.md §14). */
    fun say(text: String) { chips.say(text) }

    // ── ANOTHER DEVICE IN A SESSION (docs/SESSIONS_ACROSS_DEVICES.md §3) ──
    // Asked once, quietly, when the person's other device has written this
    // note during a session still running there: Sync first, write here
    // and merge later (the three-way merge does the rest), or a new page
    // joined to it. Every other note just opens.
    data class ElsewhereAsk(val text: String, val sessionUid: String, val noteUid: String)
    private val _elsewhere = MutableStateFlow<ElsewhereAsk?>(null)
    val elsewhere: StateFlow<ElsewhereAsk?> = _elsewhere.asStateFlow()
    private val _elsewhereSyncing = MutableStateFlow(false)
    val elsewhereSyncing: StateFlow<Boolean> = _elsewhereSyncing.asStateFlow()

    private suspend fun decideElsewhere() {
        val noteUid = metricRepository.getMetricUid(metricId)?.takeIf { it.isNotBlank() } ?: return
        val active = roomDao.observeActiveSessions().first()
        if (active.isEmpty()) return
        val rooms = roomDao.observeRooms().first().associateBy { it.id }
        val writersJson = settings.knownWriters.first()
        val myUser = runCatching { settings.getOrCreateUserUid() }.getOrNull()
        // each session classified on its own: a shared room may run several at once, one per person
        val split = com.eumeter.app.family.OwnSessions.split(
            appContext, active, rooms, com.eumeter.app.family.OwnSessions.followed.value, writersJson, myUser,
        )
        val others = active.filter { split.whose[it.uid] == com.eumeter.ui.room.SessionsAcross.Whose.MY_OTHER_DEVICE }
        if (others.isEmpty()) return
        val known = runCatching { org.json.JSONObject(writersJson) }.getOrDefault(org.json.JSONObject())
        val decision = com.eumeter.ui.note.NoteElsewhere.decide(
            noteUid = noteUid,
            touches = periodVersions().map { com.eumeter.ui.note.NoteElsewhere.Touch(it.writerId, it.timestamp) },
            others = others.map { com.eumeter.ui.note.NoteElsewhere.OtherSession(it.uid, it.startedAt) },
            myWriterId = com.eumeter.app.domain.sync.SyncStamp.writerId,
            foreignWriters = com.eumeter.app.family.OwnSessions.foreignWriters(known, myUser),
            answered = com.eumeter.ui.note.NoteElsewhere.answeredSet(),
        )
        val ask = decision as? com.eumeter.ui.note.NoteElsewhere.Decision.Ask ?: return
        val roomName = others.firstOrNull { it.uid == ask.sessionUid }?.let { rooms[it.roomId]?.name }
        val now = System.currentTimeMillis()
        _elsewhere.value = ElsewhereAsk(
            text = com.eumeter.ui.note.NoteElsewhere.sentence(
                com.eumeter.app.family.OwnSessions.writerOf(known, ask.writerId)?.deviceName, ask.at, now,
                com.eumeter.ui.room.SessionsAcross.syncGap(
                    com.eumeter.app.ui.EusyncRooms.lastSyncAtFor(appContext, roomName), now,
                ),
            ),
            sessionUid = ask.sessionUid,
            noteUid = noteUid,
        )
    }

    private fun answerElsewhere() {
        _elsewhere.value?.let { com.eumeter.ui.note.NoteElsewhere.markAnswered(it.noteUid, it.sessionUid) }
        _elsewhere.value = null
        _elsewhereSyncing.value = false
    }

    /** "Sync first": a quick exchange of everything; what arrives reloads a
     *  clean editor or merges three-way into typed text — never replaces it. */
    fun elsewhereSyncFirst() {
        _elsewhereSyncing.value = true
        runCatching {
            appContext.sendBroadcast(
                android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
                    .setPackage("com.eumeter.eusync")
                    .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("quick", true),
            )
        }
        viewModelScope.launch {
            // The strip goes once something arrives, or after a minute regardless.
            kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                com.eumeter.app.domain.SyncEvents.ingestTick.drop(1).first()
            }
            answerElsewhere()
        }
    }

    /** "Write here, merge later": the editor as it is. */
    fun elsewhereOpenHere() = answerElsewhere()

    /** "New page, joined to it": a page beside this note, opened at once. */
    fun elsewhereNewPage(onOpen: (Long) -> Unit) {
        answerElsewhere()
        viewModelScope.launch {
            val id = runCatching { looseNotes.createJoined(metricId) }.getOrNull() ?: return@launch
            onOpen(id)
        }
    }

    // ── JOINED PAGES (ui-core JoinedPages): shown together ─────────────
    data class JoinedInfo(
        /** (id, name) of the note this one is a page of. */
        val joinedTo: Pair<Long, String>? = null,
        /** (id, name) of the pages joined to this note. */
        val pages: List<Pair<Long, String>> = emptyList(),
    )
    private val _joined = MutableStateFlow(JoinedInfo())
    val joined: StateFlow<JoinedInfo> = _joined.asStateFlow()
    /** Started from init once metricId is set (declared further down). */
    private fun observeJoined() {
        viewModelScope.launch {
            val myUid = metricRepository.getMetricUid(metricId)?.takeIf { it.isNotBlank() } ?: return@launch
            metricDao.observeConfigMentioning(myUid).collect { rows ->
                val me = metricRepository.getMetricById(metricId)
                val to = com.eumeter.ui.note.JoinedPages.joinedTo(me?.config)
                    ?.let { metricDao.getByUidLive(it) }?.let { it.id to it.name }
                _joined.value = JoinedInfo(
                    joinedTo = to,
                    pages = rows.filter { com.eumeter.ui.note.JoinedPages.isPageOf(it.config, myUid) && it.id != metricId }
                        .sortedBy { it.createdAt }.map { it.id to it.name },
                )
            }
        }
    }

    /** "Merge in": the page's words at the end of this note, saved on this
     *  editor's own chain; then the page is archived, marked merged — every
     *  word stays in its history. */
    fun mergeInJoined(pageId: Long) {
        viewModelScope.launch {
            val pageText = metricRepository.getLatestEntry(pageId)?.takeIf { !it.isReset }?.valueText.orEmpty()
            val doc = buildDoc(_pages.value)
            val merged = com.eumeter.ui.note.JoinedPages.mergeIn(doc, pageText)
            if (merged != doc) {
                _pages.value = parsePages(merged)
                _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
                save()
            }
            saveScope.launch {
                runCatching {
                    looseNotes.finish(pageId, deleteEmpty = false)
                    metricRepository.getMetricById(pageId)?.let { m ->
                        metricRepository.updateMetric(m.copy(config = com.eumeter.ui.note.JoinedPages.markMerged(m.config)))
                    }
                    archiveNoteUseCase(pageId)
                }
            }
        }
    }

    // ── Filing (FILING_CABINET_SPEC.md §16) ─────────────────────────────
    // Where this note lives, as the chip under the title shows it, and the
    // File-in picker that moves it: the same move a drop onto a door does.
    private val _filing = MutableStateFlow<com.eumeter.app.domain.usecase.FileNoteUseCase.FilingLabel?>(null)
    val filing: StateFlow<com.eumeter.app.domain.usecase.FileNoteUseCase.FilingLabel?> = _filing.asStateFlow()
    private val _fileDestinations = MutableStateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?>(null)
    val fileDestinations: StateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?> = _fileDestinations.asStateFlow()
    fun refreshFiling() { viewModelScope.launch { _filing.value = fileNote.label(metricId) } }
    fun openFileIn() { viewModelScope.launch { _fileDestinations.value = fileNote.destinations(metricId) } }
    fun closeFileIn() { _fileDestinations.value = null }
    fun fileAt(key: String, newDrawerName: String? = null, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val where = fileNote.fileAt(metricId, key, newDrawerName)
            _fileDestinations.value = null
            _metric.value = metricRepository.getMetricById(metricId)
            refreshFiling()
            onDone(where)
        }
    }

    /**
     * Leaving an UNTITLED note (the compose button's): settle it on the
     * save lane AFTER the leave-save — empty is deleted, written is named
     * from its text (NewLooseNoteUseCase.finish).
     */
    fun finishUntitled() {
        if (discarded) return
        if (!com.eumeter.app.domain.model.Filing.isAutoNamed(_metric.value?.config)) return
        saveScope.launch { runCatching { looseNotes.finish(metricId) } }
    }

    /** Named while filing (File in…): the name is the person's now, so
     *  auto-naming on the way out stops. */
    fun renameUntitled(name: String) {
        val t = name.trim()
        if (t.isBlank()) return
        saveScope.launch {
            val m = metricRepository.getMetricById(metricId) ?: return@launch
            val cfg = runCatching { org.json.JSONObject(com.eumeter.app.domain.model.Filing.withUntitled(m.config, untitled = false)) }
                .getOrDefault(org.json.JSONObject())
            cfg.remove(com.eumeter.app.domain.model.Filing.AUTO_NAME_KEY)
            if (cfg.has("displayName")) cfg.put("displayName", t)
            metricRepository.updateMetric(m.copy(name = t, config = cfg.toString()))
            _metric.value = metricRepository.getMetricById(metricId)
        }
    }

    /** True once the person chose Discard: no save, no naming, on the way out. */
    @Volatile private var discarded = false
    val isUntitled: Boolean get() = com.eumeter.app.domain.model.Filing.isUntitled(_metric.value?.config)

    /** DELETE this note (the editor's bin, after the ask): what was typed is
     *  saved first, then the note is archived — ArchiveNoteUseCase. */
    fun archiveNote() {
        saveIfDirty()
        discarded = true
        saveScope.launch { runCatching { archiveNoteUseCase(metricId) } }
    }

    /** Discard this untitled note on purpose (the explicit button), text or not. */
    fun discardUntitled() {
        if (!isUntitled) return
        discarded = true
        saveScope.launch { runCatching { looseNotes.discard(metricId) } }
    }

    /**
     * True while a big ingest is rewriting the record.
     *
     * The editor STANDS DOWN rather than taking text it might lose: on
     * 2026-09-10 a vault import from the desktop landed as a 65 MB journal,
     * the phone spent minutes ingesting it with every screen still looking
     * ready, and a note edited during that window was gone afterwards.
     * Showing a working editor over a record that is being replaced is the
     * bug — not the slowness.
     */
    val ingestBusy: StateFlow<Boolean> = ingestBusy.busy

    /**
     * Resolve a `[[wiki link]]` to the note it names, or null.
     *
     * Matched against the label the note SHOWS — which is its config
     * displayName when it has one, not its stored row name — because that is
     * the name a person reading the document typed into the link. Case is
     * ignored and an Obsidian-style path or ".md" suffix is trimmed, so
     * "[[notes/Some Note.md]]" finds "Some Note", exactly as the desktop
     * resolves it (StandingNotesScreen.openNoteLink).
     *
     * Null when nothing matches: an imported vault is full of links to notes
     * that were never brought across, and an inert link is the honest answer
     * rather than navigation that goes somewhere wrong.
     */
    suspend fun resolveWikiLink(target: String): Long? {
        val want = target.substringAfterLast('/').removeSuffix(".md").trim()
        if (want.isBlank()) return null
        // Names are unique PER RECORD, so "[[Diary]]" in a room note may
        // name the room's Diary while the personal record has one too. The
        // note's own record wins; any other record's note is the fallback.
        val notes = metricRepository.observeAll().first()
            .filter { it.inputType in NOTE_LINK_TYPES && !it.isArchived }
        val exact = notes.filter { it.name == want }
        val loose = notes.filter { it.label().equals(want, ignoreCase = true) }
        val candidates = exact.ifEmpty { loose }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.single().id
        val scopes = runCatching { nameScope.snapshot() }.getOrNull() ?: return candidates.first().id
        val mine = scopes.scopeRoomId(metricId)
        return (candidates.firstOrNull { scopes.scopeRoomId(it.id) == mine } ?: candidates.first()).id
    }

    // ── Add a window (from the note itself) ─────────────────────────────
    private val _windowDestinations = MutableStateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?>(null)
    val windowDestinations: StateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?> = _windowDestinations.asStateFlow()
    fun openAddWindow() {
        viewModelScope.launch {
            val dests = addWindowUseCase.destinations(metricId)
            // THE COMPUTER, as one more place to look at this note (docs/DEVICE_LINK.md L1): only while eusync's Nearby
            // has "Open on the other device" on. eumeter itself holds no Bluetooth: eusync carries the note's family link.
            val nearby = withContext(Dispatchers.IO) { runCatching { com.eumeter.seam.EuNearby.offers(appContext, com.eumeter.common.LinkFrames.OPEN) }.getOrDefault(false) }
            _windowDestinations.value = if (nearby) dests + com.eumeter.ui.cabinet.WindowDestination(NEARBY_KEY, "On your computer", "Opens this note in eumeter there, by eusync's Nearby") else dests
        }
    }
    fun closeAddWindow() { _windowDestinations.value = null }
    fun addWindow(key: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(addWindowUseCase.add(metricId, key)); _windowDestinations.value = null }
    }

    companion object {
        /** The "On your computer" row in Add a window (not a place on this phone). */
        const val NEARBY_KEY = "nearby:computer"
    }

    /** "On your computer": the note's family link opened there; [onDone] hears null when it went, else why not. */
    fun openOnComputer(onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val why = withContext(Dispatchers.IO) {
                val uid = metricRepository.getMetricUid(metricId)?.takeIf { it.isNotBlank() } ?: return@withContext "This note can't be named yet."
                val link = com.eumeter.ui.files.core.EumeterAsks.noteLink(uid, metric.value?.name)
                runCatching { com.eumeter.seam.EuNearby.openOnComputer(appContext, link.format(), metric.value?.name.orEmpty()) }.getOrElse { "It could not be sent." }
            }
            _windowDestinations.value = null
            onDone(why)
        }
    }

    /** A version of this note that arrived from another device and is NOT in
     *  the text on screen — a concurrent-edit fork (VersionGraph). Shown until
     *  the next save, which lists it as a parent and resolves the fork. */
    data class ForkVersion(
        val uid: String,
        val text: String,
        val deviceName: String,
        val timestamp: Long,
        /** The version both sides grew from — what tells an addition from
         *  a deletion. Null for history that predates parent tracking. */
        val baseText: String? = null,
        /** The two sides' words (ui-core VersionSides): when each was
         *  written, which is newer, what each changed, the device as one
         *  part — never two labels alike, even when one device wrote both
         *  (Jim, 2026-11-22: "keep model1 / keep model1 … useless"). */
        val labels: com.eumeter.ui.note.VersionSides.Labels = com.eumeter.ui.note.VersionSides.of(
            com.eumeter.ui.note.VersionSides.Side("this device", null),
            com.eumeter.ui.note.VersionSides.Side(deviceName, timestamp),
            System.currentTimeMillis(), java.time.ZoneId.systemDefault(),
        ),
        /** What the fork does to the text on screen, in words:
         *  "adds 3 lines and removes 12". */
        val summary: String = "",
        /** Whether each side was written on THIS device — the review
         *  shades another device's changes a step cooler. */
        val mineIsSelf: Boolean = true,
        val theirsIsSelf: Boolean = false,
    )

    private val _forks = MutableStateFlow<List<ForkVersion>>(emptyList())
    val forks: StateFlow<List<ForkVersion>> = _forks.asStateFlow()

    /** uid of the version row whose text the editor currently descends from. */
    private var headUid: String? = null

    /**
     * Live version rows for this note, SCOPED TO THE CURRENT PERIOD.
     *
     * A fixed-period note is reset at each boundary — the old text is
     * closed off and the next period starts blank. Versions on opposite
     * sides of a reset are separate documents, so they must never be
     * offered as a fork or fed to a merge. Reset rows carry no uid and no
     * parents, so the DAG cannot see them; they are applied here instead.
     */
    private suspend fun periodVersions(): List<com.eumeter.app.domain.model.VersionMeta> =
        withContext(Dispatchers.IO) {
            // ONLY THE CURRENT PERIOD, AND NO TEXT. This used to read EVERY
            // version of the note ever written, full text, to find the
            // boundaries — a daily note's whole year, twice on open and
            // twice on every sync tick, on the main thread: "multiple
            // seconds for a letter to appear" (Jim, 2026-10-09). Two
            // one-number queries find the period; its rows are read as
            // graph metadata only; a version's words are loaded by uid when
            // a merge or review actually needs them. The period rule is
            // unchanged: a version stamped exactly on a boundary belongs to
            // the period that boundary opens.
            val newestTs = metricRepository.getLatestVersionTimestamp(metricId)
                ?: return@withContext emptyList()
            val resets = metricRepository.getResetTimestamps(metricId)
            // closed by a submit (or a reset) since: finished history, never merged into the cleared note
            if (resets.any { it > newestTs }) return@withContext emptyList()
            val start = resets.maxOrNull() ?: 0L
            metricRepository.getVersionMetasFrom(metricId, start)
        }

    /** One version's words, fetched when needed. */
    private suspend fun textOf(uid: String?): String =
        uid?.let { metricRepository.getEntryByUid(it)?.valueText } ?: ""

    private fun graphOf(metas: List<com.eumeter.app.domain.model.VersionMeta>) = metas.map {
        com.eumeter.app.domain.sync.VersionGraph.V(
            uid = it.uid,
            parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(it.basedOnUids),
            stamp = it.timestamp,
            writerId = it.writerId,
            syncStamp = it.updatedAt,
        )
    }

    /** One load of the period's version shapes, shared by the merge attempt
     *  and the fork banner. */
    private suspend fun settleForks() {
        val metas = periodVersions()
        if (!tryAutoMerge(metas)) refreshForks(metas)
    }

    private suspend fun refreshForks(metas: List<com.eumeter.app.domain.model.VersionMeta>) {
        // READ THE EDITOR'S STATE HERE, on the caller's thread; the graph
        // work below runs off the main thread so typing never waits on it.
        val head = headUid
        val mineText = buildDoc(_pages.value)
        val selfId = settings.getOrCreateInstallId()
        val known = runCatching {
            org.json.JSONObject(settings.knownWriters.first())
        }.getOrDefault(org.json.JSONObject())
        _forks.value = withContext(Dispatchers.Default) {
            computeForks(metas, head, mineText, selfId, known)
        }
    }

    private suspend fun computeForks(
        metas: List<com.eumeter.app.domain.model.VersionMeta>,
        head: String?,
        mineText: String,
        selfId: String,
        known: org.json.JSONObject,
    ): List<ForkVersion> {
        val graph = graphOf(metas)
        val analysis = com.eumeter.app.domain.sync.VersionGraph.analyze(graph)
        if (analysis.buriedTipUids.isEmpty()) return emptyList()
        val byUid = metas.associateBy { it.uid }
        fun nameOf(w: String?): String = writerName(w, selfId, known)
        // The text on screen descends from headUid (the graph's current
        // version, unless a save is still in flight). Its writer and time
        // name the "mine" side; the base is the nearest version it shares
        // with the fork, so the picker can say added/removed, not just
        // "only here".
        val mineUid = head?.takeIf { it in byUid } ?: analysis.currentUid
        val mineRow = mineUid?.let { byUid[it] }
        val mineName = nameOf(mineRow?.writerId)
        return analysis.buriedTipUids.mapNotNull { uid ->
            val v = byUid[uid] ?: return@mapNotNull null
            val theirsName = nameOf(v.writerId)
            val baseText = mineUid?.let {
                com.eumeter.app.domain.sync.VersionGraph.commonAncestor(graph, it, uid)
            }?.let { textOf(it) }
            val theirs = textOf(uid)
            val pieces = com.eumeter.app.domain.sync.TextPieces.best(baseText, mineText, theirs)
            ForkVersion(
                uid = uid,
                text = theirs,
                deviceName = theirsName,
                timestamp = v.timestamp,
                baseText = baseText,
                labels = sideLabels(mineName, mineRow?.timestamp, mineRow?.writerId, theirsName, v.timestamp, v.writerId, baseText, pieces),
                summary = if (baseText != null) {
                    com.eumeter.app.domain.sync.TextPieces.describeTheirs(
                        com.eumeter.app.domain.sync.TextPieces.summarize(pieces),
                    )
                } else "",
                mineIsSelf = mineRow?.writerId == selfId,
                theirsIsSelf = v.writerId == selfId,
            )
        }
    }

    /** "this device", the known name for a writer, or "another device". */
    private fun writerName(w: String?, selfId: String, known: org.json.JSONObject): String = when {
        w == selfId -> "this device"
        !w.isNullOrBlank() ->
            com.eumeter.app.domain.usecase.RoomSyncSupport.writerDisplay(known, w)
                ?: "another device"
        else -> "another device"
    }

    /**
     * RE-REVIEW A MERGE FROM HISTORY (Jim, 2026-09-22: a misclick must be
     * recoverable). A merge version lists both tips as parents, so the
     * whole review can be rebuilt from the record: the two parents are the
     * two sides, their common ancestor the base. Done saves a NEW version on
     * top — history is never rewritten, the old ruling stays in it too.
     */
    fun reopenReview(entry: com.eumeter.app.domain.model.MetricEntry) {
        val parentUids = com.eumeter.app.domain.sync.VersionGraph.parentsOf(entry.basedOnUids)
        if (parentUids.size < 2) return
        viewModelScope.launch {
            // The two parents' words, and the graph's SHAPE for the base.
            val a = metricRepository.getEntryByUid(parentUids[0]) ?: return@launch
            val b = metricRepository.getEntryByUid(parentUids[1]) ?: return@launch
            val selfId = settings.getOrCreateInstallId()
            val known = runCatching {
                org.json.JSONObject(settings.knownWriters.first())
            }.getOrDefault(org.json.JSONObject())
            // "Mine" is the side written here when there is one; the other
            // is what arrived. With neither (or both) written here, the
            // first parent is mine — the order the merge itself used.
            val (mine, theirs) = if (a.writerId != selfId && b.writerId == selfId) b to a else a to b
            val graph = graphOf(metricRepository.getVersionMetasFrom(metricId, 0L))
            val baseText = com.eumeter.app.domain.sync.VersionGraph
                .commonAncestor(graph, mine.uid!!, theirs.uid!!)
                ?.let { textOf(it) }
            val mineName = writerName(mine.writerId, selfId, known)
            val theirsName = writerName(theirs.writerId, selfId, known)
            val mineText = mine.valueText ?: ""
            val theirsText = theirs.valueText ?: ""
            val pieces = com.eumeter.app.domain.sync.TextPieces.best(baseText, mineText, theirsText)
            _picking.value = ForkPick(
                fork = ForkVersion(
                    uid = theirs.uid!!,
                    text = theirsText,
                    deviceName = theirsName,
                    timestamp = theirs.timestamp,
                    baseText = baseText,
                    labels = sideLabels(mineName, mine.timestamp, mine.writerId, theirsName, theirs.timestamp, theirs.writerId, baseText, pieces),
                    summary = if (baseText != null) {
                        com.eumeter.app.domain.sync.TextPieces.describeTheirs(
                            com.eumeter.app.domain.sync.TextPieces.summarize(pieces),
                        )
                    } else "",
                    mineIsSelf = mine.writerId == selfId,
                    theirsIsSelf = theirs.writerId == selfId,
                ),
                pieces = pieces,
            )
        }
    }

    /**
     * CONFLICT RESOLUTION, the ordinary kind: two people wrote over each
     * other on the same lines, and only a person can say which reading is
     * right. These are the three normal answers — take theirs, keep mine,
     * or see both side by side and edit — none of which is an error state.
     *
     * Every option saves a version listing BOTH tips as parents, so the
     * fork resolves structurally whichever way it goes, and both original
     * versions remain in history regardless.
     */
    fun resolveForkTakeTheirs(fork: ForkVersion) {
        applyResolution(fork, fork.text)
    }

    fun resolveForkKeepMine(fork: ForkVersion) {
        applyResolution(fork, buildDoc(_pages.value))
    }

    /**
     * PICK WHAT BELONGS, rather than pasting both versions into the note.
     *
     * The old "combine" wrote both readings into the document — with git's
     * markers at first, then with labels — and left the user to delete the
     * half they did not want. Either way the note ends up holding merge
     * bookkeeping as literal text, in the middle of their own writing, and
     * the tidying is manual work that is easy to leave half-done.
     *
     * Instead the two versions are split into runs of lines and offered as
     * choices ([TextPieces]). The document is only ever written with the
     * lines the user kept — no markers, no labels, no junk to clean up
     * afterwards.
     */
    fun openForkPicker(fork: ForkVersion) {
        _picking.value = ForkPick(
            fork = fork,
            // With the base known, each run says what happened to it —
            // added on one device, removed on the other — and a removal
            // starts unticked, because a deletion made on purpose is not
            // something the other device gets to veto by default.
            pieces = com.eumeter.app.domain.sync.TextPieces.best(
                base = fork.baseText,
                mine = buildDoc(_pages.value),
                theirs = fork.text,
            ),
        )
    }

    /** The fork currently being picked apart, with its live choices. */
    data class ForkPick(
        val fork: ForkVersion,
        val pieces: List<com.eumeter.app.domain.sync.TextPieces.Piece>,
    ) {
        /** The note exactly as it would be saved right now. */
        val preview: String get() = com.eumeter.app.domain.sync.TextPieces.apply(pieces)
    }

    private val _picking = MutableStateFlow<ForkPick?>(null)
    val picking: StateFlow<ForkPick?> = _picking.asStateFlow()

    /** The tick: this change applies. */
    fun acceptPiece(index: Int) {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(pieces = com.eumeter.app.domain.sync.TextPieces.accept(cur.pieces, index))
    }

    /** The cross: this change is undone. */
    fun rejectPiece(index: Int) {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(pieces = com.eumeter.app.domain.sync.TextPieces.reject(cur.pieces, index))
    }

    fun reopenPiece(index: Int) {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(pieces = com.eumeter.app.domain.sync.TextPieces.unresolve(cur.pieces, index))
    }

    /** Edited in place before ruling on it. */
    fun editPiece(index: Int, text: String) {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(pieces = com.eumeter.app.domain.sync.TextPieces.edit(cur.pieces, index, text))
    }

    fun pickAll() {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(
            pieces = com.eumeter.app.domain.sync.TextPieces.keepEverything(cur.pieces),
        )
    }

    /** Back to what the automatic merge would write. */
    fun pickMerged() {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(
            pieces = com.eumeter.app.domain.sync.TextPieces.keepMerged(cur.pieces),
        )
    }

    fun pickSide(mine: Boolean) {
        val cur = _picking.value ?: return
        _picking.value = cur.copy(
            pieces = com.eumeter.app.domain.sync.TextPieces.keepOnly(
                cur.pieces,
                if (mine) com.eumeter.app.domain.sync.TextPieces.Side.MINE
                else com.eumeter.app.domain.sync.TextPieces.Side.THEIRS,
            ),
        )
    }

    fun cancelPicking() { _picking.value = null }

    /** Save the note as the choices describe it, resolving the fork. */
    fun commitPicking() {
        val cur = _picking.value ?: return
        _picking.value = null
        applyResolution(cur.fork, cur.preview)
    }

    /** When the editor's current text was saved — for labelling a combine. */
    private var headSavedAt: Long = 0L

    private fun savedAtForHead(): Long =
        if (headSavedAt > 0L) headSavedAt else System.currentTimeMillis()

    /** "26 Aug, 14:03" — a date and time, which is what actually tells the
     *  user which version is which. */
    /** The two sides' words for a fork or a re-reviewed merge (ui-core VersionSides); each side's delta when they share a base. */
    private fun sideLabels(
        mineName: String, mineAt: Long?, mineWriter: String?,
        theirsName: String, theirsAt: Long?, theirsWriter: String?,
        baseText: String?, pieces: List<com.eumeter.app.domain.sync.TextPieces.Piece>,
    ) = com.eumeter.ui.note.VersionSides.of(
        com.eumeter.ui.note.VersionSides.Side(mineName, mineAt, mineWriter?.takeIf { it.isNotBlank() }),
        com.eumeter.ui.note.VersionSides.Side(theirsName, theirsAt, theirsWriter?.takeIf { it.isNotBlank() }),
        System.currentTimeMillis(), java.time.ZoneId.systemDefault(),
        if (baseText != null) com.eumeter.app.domain.sync.TextPieces.summarize(pieces) else null,
    )

    private fun applyResolution(fork: ForkVersion, text: String) {
        val parents = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(
            listOfNotNull(headUid) + listOf(fork.uid),
        )
        val newUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        headUid = newUid
        headSavedAt = System.currentTimeMillis()
        savedContent = text
        _pages.value = parsePages(text)
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
        _forks.value = _forks.value.filterNot { it.uid == fork.uid }
        saveScope.launch {
            logMetricEntry(
                metricId = metricId,
                valueText = text,
                uid = newUid,
                basedOnUids = parents,
                tags = _periodTags.value,
                resolvedSession = sessionHere(),
            )
        }
    }

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .let { flow ->
            kotlinx.coroutines.flow.MutableStateFlow(emptyList<String>()).also { state ->
                viewModelScope.launch { flow.collect { state.value = it } }
            }
        }

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    // ── ONE PAST VERSION, in the real editor ─────────────────────────────
    // "Editing a submitted standing note should let you see the editor
    // again… sometimes wanna go back on daily submits and add more I
    // didn't have time to finish that's still for that day" (Jim,
    // 2026-10-09). Opened from the Log on a version row, the editor holds
    // THAT version's text and every save writes it back into that row —
    // the day's final text, amended, still on its day. No forks, no
    // merges, no sync ticks: a past version is one row, not a live head.
    private val versionEntryId: Long = savedStateHandle["entryId"] ?: -1L
    val versionMode: Boolean get() = versionEntryId > 0L
    private val pastVersion = logMetricEntry.pastVersion(versionEntryId)
    private val _versionTitle = MutableStateFlow<String?>(null)
    /** "Fri 9 Oct, 14:30" for the version being edited; null for the live note. */
    val versionTitle: StateFlow<String?> = _versionTitle.asStateFlow()

    private val _metric = MutableStateFlow<Metric?>(null)
    val metric: StateFlow<Metric?> = _metric.asStateFlow()

    private val _pages = MutableStateFlow(listOf(NotePage("", "")))
    val pages: StateFlow<List<NotePage>> = _pages.asStateFlow()

    private val _selectedPageIndex = MutableStateFlow(0)
    val selectedPageIndex: StateFlow<Int> = _selectedPageIndex.asStateFlow()

    // True only once the note's text has actually been loaded from the DB.
    // The UI must gate its open-time focus/scroll-to-end on THIS — _pages
    // starts with a placeholder page, so pages.isNotEmpty() is true before
    // the content exists (that bug left the view scrolled to the top).
    private val _contentLoaded = MutableStateFlow(false)
    val contentLoaded: StateFlow<Boolean> = _contentLoaded.asStateFlow()

    private var savedContent: String = ""

    // ── Period tags ─────────────────────────────────────────────────────────
    // Tags that ride THIS period's note: stored on every version row saved
    // while the period is open, so the content logged at the next reset
    // carries them — and the reset row that follows carries none, which is
    // exactly what makes them period-scoped. Nothing sticky, nothing manual.
    private val _periodTags = MutableStateFlow<String?>(null)
    val periodTags: StateFlow<String?> = _periodTags.asStateFlow()
    private var tagsDirty = false

    fun setPeriodTags(tags: String?) {
        _periodTags.value = tags?.takeIf { it.isNotBlank() }
        tagsDirty = true
    }

    // ── Entry name ──────────────────────────────────────────────────────────
    // A resetting note's CURRENT entry can carry its own name (an essay's
    // title, a report's heading) — the metric is "Essays", each period's
    // entry is its own piece. Stored on every version row (entry.note) and
    // gone after reset, exactly like period tags.
    private val _entryName = MutableStateFlow<String?>(null)
    val entryName: StateFlow<String?> = _entryName.asStateFlow()

    fun setEntryName(name: String?) {
        // Stored RAW while typing (a trim here would eat the space the user
        // just typed); trimmed once at save time.
        _entryName.value = name?.takeIf { it.isNotBlank() }
        tagsDirty = true
    }

    // Saves are fire-and-forget and must survive the screen being popped
    // (the last save often fires from onDispose, moments before this
    // ViewModel is cleared and viewModelScope is cancelled). A SINGLE-LANE
    // background dispatcher keeps launch order == save order (newest doc
    // wins) WITHOUT touching the main thread — the old Main.immediate lane
    // ran DB work during composition teardown, exactly when leaving a room
    // is busiest.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saveScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    // THE SITTING THIS EDITOR BELONGS TO — resolved ONCE, at open, and
    // pinned to every save. Saves execute on the save lane moments after
    // navigation (the last one from onDispose, after leaving the room), and
    // resolving the session from live state at that point read a cleared —
    // or worse, a different — ActiveRoomStore: the note's version detached
    // from its session, and via the ownership fallback could even be
    // projected into the MAIN record instead of the room's folder. First
    // job on the single save lane, so it is complete before any save runs.
    // runCatching, NOT because failure is expected: a thrown resolution
    // would poison this Deferred and every save's await() with it — the
    // editor's text silently never reaching the record is the one outcome
    // that must be impossible. Unresolvable = general recording, the same
    // thing a note opened outside any room gets.
    @Volatile private var restoredSession: Long? = null
    private suspend fun sessionHere() = sessionAtOpen.await().let { s -> restoredSession?.let { logMetricEntry.afterRestore(s, it) } ?: s }
    private val sessionAtOpen = saveScope.async {
        runCatching { logMetricEntry.resolveSessionNow(metricId) }
            .getOrDefault(com.eumeter.app.domain.usecase.ResolvedSession(null))
    }

    // OPENING IS LOOKING (2026-11-21): the same note read through the editor's pages is not a change —
    // comparing raw text called an untouched paged note dirty, and leaving it saved a new version
    // (stamped with the room's session). ui-core NotePages.sameDoc; OpenNeverWritesTest.
    val isDirty: Boolean get() = !com.eumeter.ui.note.sameDoc(buildDoc(_pages.value), savedContent) || tagsDirty

    /**
     * Leaving the editor commits what you wrote (Jim: every change
     * committed, push/pull regularly). Queued on the SAVE lane, not fired
     * directly: the last save often lands from onDispose moments before
     * this runs, and pushing first would journal the document as it was
     * BEFORE that save. Single-lane ordering makes "after every save" free.
     */
    override fun onCleared() {
        super.onCleared()
        saveScope.launch { quickPush.request("note-close") }
    }

    init {
        if (versionMode) viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            _filing.value = fileNote.label(metricId)
            val row = metricRepository.getEntryById(versionEntryId)
            val text = row?.valueText ?: ""
            _periodTags.value = row?.tags
            _entryName.value = row?.note
            headUid = null
            headSavedAt = row?.timestamp ?: 0L
            savedContent = text
            _pages.value = parsePages(text)
            _versionTitle.value = row?.let {
                java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("EEE yyyy/MM/dd HH:mm", "EEE yyyy/MM/dd"), java.util.Locale.getDefault()).format(java.util.Date(it.timestamp))
            }
            _contentLoaded.value = true
        } else viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            _filing.value = fileNote.label(metricId)
            val latest = metricRepository.getLatestEntry(metricId)
            val text = latest?.valueText ?: ""
            // A reset row as the latest entry = a fresh period = fresh tags/name.
            _periodTags.value = latest?.takeIf { !it.isReset }?.tags
            _entryName.value  = latest?.takeIf { !it.isReset }?.note
            headUid = latest?.takeIf { !it.isReset }?.uid
            headSavedAt = latest?.takeIf { !it.isReset }?.timestamp ?: 0L
            savedContent = text
            _pages.value = parsePages(text)
            _contentLoaded.value = true
            runCatching { decideElsewhere() }
            observeJoined()
            // MERGE AT OPEN, before asking. Merge-on-arrival normally did
            // this already; when it did not (the ingest that brought the
            // fork ran without it, or the fork formed on this device) the
            // editor is clean right now, which is exactly when the
            // three-way merge is safe. Only what it cannot settle is shown.
            settleForks()
        }
        // Opening a standing note is THE freshness moment (Jim: pulling a
        // standing note as soon as it is opened comes above all else): you
        // opened it to read the latest, so this check jumps the routine
        // debounce and waits its turn if a sweep is already running, rather
        // than being dropped. The fast path keeps an unchanged one near-free.
        if (!versionMode) {
            viewModelScope.launch { syncCheck.request("note-open", priority = true) }
            viewModelScope.launch {
                com.eumeter.app.domain.SyncEvents.ingestTick.drop(1).collect {
                    onExternalChange()
                }
            }
        }
    }

    /**
     * Three-way merges any incoming fork into the current text, using the
     * version both sides descend from as the base. Returns true when it
     * merged and saved — the caller then has nothing left to surface.
     *
     * Deliberately conservative about when it runs:
     *  - only when the editor is CLEAN. A dirty editor means the user is
     *    mid-sentence; rewriting their text under the cursor would be worse
     *    than any merge is good. Their save forks as before, and the merge
     *    happens then instead.
     *  - only when a common ancestor exists. Legacy rows predating parent
     *    tracking have no base, and a merge without one is a guess.
     *  - only when the merge is CLEAN. A conflict is exactly the case that
     *    needs judgement, so it falls through to the banner rather than
     *    writing conflict markers into someone's prose behind their back.
     *
     * The merge result is saved as a normal version listing BOTH tips as
     * parents, so it resolves the fork structurally — the same shape a
     * manual merge produced, just without the manual part.
     */
    private suspend fun tryAutoMerge(metas: List<com.eumeter.app.domain.model.VersionMeta>): Boolean {
        if (isDirty) return false
        val found = withContext(Dispatchers.Default) { findCleanMerge(metas) } ?: return false
        val (mergedText, currentUid, forkUid) = found
        val parents = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(
            listOf(currentUid, forkUid),
        )
        val newUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        headUid = newUid
        headSavedAt = System.currentTimeMillis()
        savedContent = mergedText
        _pages.value = parsePages(mergedText)
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
        _forks.value = emptyList()
        _autoMergedAt.value = System.currentTimeMillis()
        saveScope.launch {
            logMetricEntry(
                metricId = metricId,
                valueText = mergedText,
                uid = newUid,
                basedOnUids = parents,
                resolvedSession = sessionHere(),
            )
        }
        return true
    }

    /** The graph half of [tryAutoMerge], off the main thread: (merged text,
     *  current uid, fork uid) when the one fork merges cleanly and changes
     *  something; null otherwise. Three texts are read — current, fork,
     *  base — and no others. */
    private suspend fun findCleanMerge(
        metas: List<com.eumeter.app.domain.model.VersionMeta>,
    ): Triple<String, String, String>? {
        val graph = graphOf(metas)
        val analysis = com.eumeter.app.domain.sync.VersionGraph.analyze(graph)
        val currentUid = analysis.currentUid ?: return null
        val forkUid = analysis.buriedTipUids.firstOrNull() ?: return null
        // THE BASE, OR NO MERGE AT ALL — VersionGraph.mergeBase. Two chain
        // roots (both wrote a fresh note's first lines) merge against the
        // empty document; a version whose parent this device never
        // received does NOT: that hole is how a 64 K note became 128 K
        // with everything twice (2026-10-11). [known] is every uid of the
        // note, any period, so a parent on the far side of a reset is not
        // mistaken for a missing one.
        val currentText = textOf(currentUid)
        val theirsText = textOf(forkUid)
        val known = metricRepository.getVersionMetasFrom(metricId, 0L).map { it.uid }.toSet()
        val baseText = when (
            val b = com.eumeter.app.domain.sync.VersionGraph.mergeBase(
                graph, known, currentUid, forkUid, currentText, theirsText,
            )
        ) {
            is com.eumeter.app.domain.sync.VersionGraph.MergeBase.Version -> textOf(b.uid)
            com.eumeter.app.domain.sync.VersionGraph.MergeBase.Empty -> ""
            com.eumeter.app.domain.sync.VersionGraph.MergeBase.Unsafe -> return null
        }
        val result = com.eumeter.app.domain.sync.TextMerge.merge(
            base = baseText,
            mine = currentText,
            theirs = theirsText,
        )
        if (!result.clean) return null
        // Nothing actually differed — the fork added no content.
        if (result.merged == currentText) return null
        return Triple(result.merged, currentUid, forkUid)
    }

    /** Set when a merge just happened, so the UI can say so quietly rather
     *  than letting the text change under the user with no explanation. */
    private val _autoMergedAt = MutableStateFlow(0L)
    val autoMergedAt: StateFlow<Long> = _autoMergedAt.asStateFlow()

    /** Foreign changes were just ingested. Refresh the fork banner; an
     *  UNTOUCHED editor also follows the world (reload) — a dirty one keeps
     *  the user's text, and their save forks against the newcomer, which the
     *  banner then surfaces. */
    private suspend fun onExternalChange() {
        submitting?.join()      // else a sync at that moment would put the submitted text back on the cleared page
        // AUTO-MERGE FIRST (Jim: git has done line management well for
        // ages — don't hand the user two documents and call it a feature).
        // Most concurrent edits are additions and deletions in different
        // places; those combine themselves. Only genuinely contradictory
        // edits — the same line rewritten two ways — still need a person.
        val metas = periodVersions()
        if (tryAutoMerge(metas)) return
        refreshForks(metas)
        if (isDirty) return
        val latest = metricRepository.getLatestEntry(metricId)?.takeIf { !it.isReset }
        val text = latest?.valueText ?: ""
        if (text != savedContent) {
            savedContent = text
            headUid = latest?.uid
            headSavedAt = latest?.timestamp ?: 0L
            _periodTags.value = latest?.tags
            _entryName.value = latest?.note
            _pages.value = parsePages(text)
            _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
        }
    }

    /** Switching pages persists pending edits — autosave, no save/discard ceremony. */
    fun selectPage(index: Int) {
        saveIfDirty()
        _selectedPageIndex.value = index.coerceIn(0, _pages.value.lastIndex)
    }

    /**
     * The person's LAST edit to the page emptied it on purpose: a wholly selected page deleted or cut in one step
     * (ui-core emptiedAllAtOnce). Only that lets an automatic save write an empty note; a run of Backspace, undo,
     * a reload or sync never sets it.
     */
    private var emptiedOnPurpose = false

    fun updateCurrentPage(newText: String, emptiedOnPurpose: Boolean = false) {
        val idx = _selectedPageIndex.value
        if (newText != _pages.value.getOrNull(idx)?.content) this.emptiedOnPurpose = emptiedOnPurpose
        _pages.value = _pages.value.toMutableList().also { it[idx] = it[idx].copy(content = newText) }
    }

    fun addPage(name: String) {
        saveIfDirty()
        _pages.value = _pages.value + NotePage(name.trim(), "")
        _selectedPageIndex.value = _pages.value.lastIndex
    }

    fun save() {
        val doc = buildDoc(_pages.value)
        if (com.eumeter.ui.note.sameDoc(doc, savedContent) && !tagsDirty) return
        savedContent = doc
        emptiedOnPurpose = false
        // Every tag on the note is a tag in the list — a save from the
        // note must not leave one stranded on the entry alone (Jim,
        // 2026-10-18). insert() ignores names already there.
        if (tagsDirty) _periodTags.value?.split(' ')?.filter { it.isNotBlank() }?.let { names ->
            viewModelScope.launch { names.forEach { tagRepository.insert(it) } }
        }
        tagsDirty = false
        if (versionMode) {
            // INTO THAT ROW. The version keeps its stamp and its place in
            // its day; only its text (and title/tags) move. A fresh read
            // at write time, so a sync that touched the row meanwhile is
            // not undone wholesale.
            val name = _entryName.value?.trim()?.takeIf { it.isNotBlank() }
            val tags = _periodTags.value
            saveScope.launch {
                // an older edit of a session's note goes on top of that session's last (T88)
                pastVersion.save(doc, name, tags)
            }
            return
        }
        // Ancestry: this save descends from the loaded head AND any fork
        // versions currently shown — listing them as parents is what marks
        // the fork reviewed (a merge node, VersionGraph).
        val newUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        val parents = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(
            listOfNotNull(headUid) + _forks.value.map { it.uid },
        )
        headUid = newUid
        _forks.value = emptyList()
        saveScope.launch {
            logMetricEntry(
                metricId,
                valueText = doc,
                tags      = _periodTags.value,
                note      = _entryName.value?.trim()?.takeIf { it.isNotBlank() },
                uid       = newUid,
                basedOnUids = parents,
                resolvedSession = sessionHere(),
            )
        }
    }

    /**
     * [explicit] = the Save button. Every other caller is automatic (leaving,
     * app-switch), and an automatic save NEVER BLANKS A NOTE: replacing
     * text with nothing without the person asking is the one outcome that
     * must be impossible (2026-09-15).
     */
    fun saveIfDirty(explicit: Boolean = false) {
        if (discarded) return
        // ...but for the person's own select-all-and-delete ([emptiedOnPurpose]): that emptying is an edit, saved as a
        // new version like any other (undoable; the history keeps the old text — Jim, 2026-11-29).
        if (!explicit && buildDoc(_pages.value).isBlank() && savedContent.isNotBlank() && !emptiedOnPurpose) return
        if (isDirty) save()
    }

    /** History → "Restore this version": that text becomes the note again, saved as a new version on top. */
    fun restoreVersion(text: String) {
        // onto an empty note, it is that version's writing that goes on (and its session's: T88), not a new beginning
        if (savedContent.isBlank()) _history.value?.firstOrNull { !it.isReset && it.valueText == text }?.let { v ->
            headUid = v.uid
            restoredSession = v.sessionId
        }
        _pages.value = parsePages(text)
        save()
        // the history on screen shows the new version (the save lane is one lane: this runs after the save)
        if (_history.value != null) saveScope.launch { loadHistory() }
    }

    // ── Submit ──────────────────────────────────────────────────────────────
    /**
     * SUBMIT: log the current content as this entry's final version, then a
     * submit row — a reset row marked "submit", so every period-boundary
     * mechanism (illumination, projections, backup) treats it exactly like an
     * automatic reset — and clear for the next entry. [pageIndex] null = all
     * pages; a single page's submit carries the OTHER pages forward unchanged
     * (the to-do carry-over pattern). Title and period tags ride the
     * submitted version and start fresh, same as at a period boundary.
     */
    /** The submit being written: until its rows are in, the record still shows the note as it was before. */
    private var submitting: kotlinx.coroutines.Job? = null

    fun submit(pageIndex: Int?) {
        val pagesNow = _pages.value
        val doc = buildDoc(pagesNow)
        if (doc.isBlank()) { say("There is nothing written to submit yet"); return }
        val remainderPages =
            if (pageIndex == null) listOf(NotePage("", ""))
            else pagesNow.mapIndexed { i, p -> if (i == pageIndex) p.copy(content = "") else p }
        val remainder = if (pageIndex == null) null
            else buildDoc(remainderPages).takeIf { it.isNotBlank() }
        val tags = _periodTags.value
        val name = _entryName.value?.trim()?.takeIf { it.isNotBlank() }
        _periodTags.value = null
        _entryName.value  = null
        tagsDirty = false
        _pages.value = remainderPages
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, remainderPages.lastIndex)
        savedContent = remainder ?: ""
        // Ancestry: the submitted version descends from head + shown forks;
        // the carry-over remainder descends from the submitted version, so
        // the chain stays linear across the boundary.
        val submitUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        val submitParents = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(
            listOfNotNull(headUid) + _forks.value.map { it.uid },
        )
        val remainderUid = remainder?.let { com.eumeter.app.domain.sync.SyncStamp.newUid() }
        headUid = remainderUid
        _forks.value = emptyList()
        say(if (pageIndex == null) "Submitted \u00B7 kept in History" else "Page submitted \u00B7 kept in History")
        submitting = saveScope.launch {
            logMetricEntry(
                metricId, valueText = doc, tags = tags, note = name,
                uid = submitUid, basedOnUids = submitParents,
                resolvedSession = sessionHere(),
            )
            val t = System.currentTimeMillis()
            metricRepository.insertEntry(
                com.eumeter.app.domain.model.MetricEntry(
                    metricId  = metricId,
                    timestamp = t + 1,
                    isReset   = true,
                    note      = "submit",
                ),
            )
            remainder?.let {
                metricRepository.insertEntry(
                    com.eumeter.app.domain.model.MetricEntry(
                        metricId  = metricId,
                        timestamp = t + 2,
                        valueText = it,
                        // the pages kept are the same sitting's (they carried no session, and were missing from it)
                        sessionId = sessionHere().sessionId,
                        uid = remainderUid,
                        basedOnUids = submitUid,
                    ),
                )
            }
        }
    }

    // ── History ─────────────────────────────────────────────────────────────
    // Everything is logged anyway — let the user SEE it from inside the note:
    // edit versions, and submits (manual ones plus period resets, which are
    // automatic submits of whatever stood at the boundary).
    private val _history = MutableStateFlow<List<com.eumeter.app.domain.model.MetricEntry>?>(null)
    val history: StateFlow<List<com.eumeter.app.domain.model.MetricEntry>?> = _history.asStateFlow()

    private val _pastSessions = MutableStateFlow<Set<Long>>(emptySet())
    /** The ended sessions among the history's: their versions are changed there, not only restored here. */
    val pastSessions: StateFlow<Set<Long>> = _pastSessions.asStateFlow()

    fun loadHistory() {
        viewModelScope.launch(Dispatchers.Default) {
            val all = metricRepository
                .getRawEntriesInRange(metricId, 0, Long.MAX_VALUE)
                .sortedByDescending { it.timestamp }
            _pastSessions.value = logMetricEntry.ended(all.mapNotNull { it.sessionId }.distinct())
            _history.value = all
        }
    }

    /** Drops everything since the last save — the explicit Discard button's action. */
    fun discardEdits() {
        _pages.value = parsePages(savedContent)
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
    }
}

// NotePage / parsePages / buildDoc live in :ui-core (com.eumeter.ui.note)
// — one definition of the page format, shared with the desktop editor.

/** The metric kinds a wiki link can point at — the standing notes. */
private val NOTE_LINK_TYPES = setOf(Metric.InputType.NOTE, Metric.InputType.TODO)

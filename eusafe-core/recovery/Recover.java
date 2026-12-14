// eusafe RECOVERY — a single-file program that reads an eusafe vault with
// nothing but a recovery phrase and the vault's files. No eusafe app, no
// network, no libraries: any computer with Java 11 or newer.
//
//     java Recover.java /path/to/eulock            prints every entry
//     java Recover.java /path/to/eulock --history  ... and every older version
//
// It asks for the 24 words (numbers, commas, capitals and 4-letter
// abbreviations are fine). One wrong, missing or "?" word, or two swapped
// neighbours, is found and fixed by checking against the vault itself.
//
// It writes nothing anywhere. Everything is printed to this terminal — clear
// the screen and the scrollback afterwards.
//
// Format (docs/EUSAFE.md): each line of vault/*.eulock is
//   EL1 <keyId> <base64(nonce[12] | AES-256-GCM ciphertext | tag[16])>
// with associated data "EL1 <keyId>"; key = HKDF-SHA256(phrase bytes,
// salt "eulock/v1", info "vault-key", 32); keyId = hex of the same with info
// "key-id", 8 bytes. The phrase bytes are BIP39 (English list) entropy.
//
// Kept in step with eusafe-core by RecoverToolTest. The wordlist below is the
// official BIP39 English list; the program checks its SHA-256 before use.

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class Recover {

    static final String OFFICIAL_SHA256 = "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda";
    static final String WORDS =
        "abandon ability able about above absent absorb abstract absurd abuse access accident account accuse achieve acid " +
        "acoustic acquire across act action actor actress actual adapt add addict address adjust admit adult advance " +
        "advice aerobic affair afford afraid again age agent agree ahead aim air airport aisle alarm album " +
        "alcohol alert alien all alley allow almost alone alpha already also alter always amateur amazing among " +
        "amount amused analyst anchor ancient anger angle angry animal ankle announce annual another answer antenna antique " +
        "anxiety any apart apology appear apple approve april arch arctic area arena argue arm armed armor " +
        "army around arrange arrest arrive arrow art artefact artist artwork ask aspect assault asset assist assume " +
        "asthma athlete atom attack attend attitude attract auction audit august aunt author auto autumn average avocado " +
        "avoid awake aware away awesome awful awkward axis baby bachelor bacon badge bag balance balcony ball " +
        "bamboo banana banner bar barely bargain barrel base basic basket battle beach bean beauty because become " +
        "beef before begin behave behind believe below belt bench benefit best betray better between beyond bicycle " +
        "bid bike bind biology bird birth bitter black blade blame blanket blast bleak bless blind blood " +
        "blossom blouse blue blur blush board boat body boil bomb bone bonus book boost border boring " +
        "borrow boss bottom bounce box boy bracket brain brand brass brave bread breeze brick bridge brief " +
        "bright bring brisk broccoli broken bronze broom brother brown brush bubble buddy budget buffalo build bulb " +
        "bulk bullet bundle bunker burden burger burst bus business busy butter buyer buzz cabbage cabin cable " +
        "cactus cage cake call calm camera camp can canal cancel candy cannon canoe canvas canyon capable " +
        "capital captain car carbon card cargo carpet carry cart case cash casino castle casual cat catalog " +
        "catch category cattle caught cause caution cave ceiling celery cement census century cereal certain chair chalk " +
        "champion change chaos chapter charge chase chat cheap check cheese chef cherry chest chicken chief child " +
        "chimney choice choose chronic chuckle chunk churn cigar cinnamon circle citizen city civil claim clap clarify " +
        "claw clay clean clerk clever click client cliff climb clinic clip clock clog close cloth cloud " +
        "clown club clump cluster clutch coach coast coconut code coffee coil coin collect color column combine " +
        "come comfort comic common company concert conduct confirm congress connect consider control convince cook cool copper " +
        "copy coral core corn correct cost cotton couch country couple course cousin cover coyote crack cradle " +
        "craft cram crane crash crater crawl crazy cream credit creek crew cricket crime crisp critic crop " +
        "cross crouch crowd crucial cruel cruise crumble crunch crush cry crystal cube culture cup cupboard curious " +
        "current curtain curve cushion custom cute cycle dad damage damp dance danger daring dash daughter dawn " +
        "day deal debate debris decade december decide decline decorate decrease deer defense define defy degree delay " +
        "deliver demand demise denial dentist deny depart depend deposit depth deputy derive describe desert design desk " +
        "despair destroy detail detect develop device devote diagram dial diamond diary dice diesel diet differ digital " +
        "dignity dilemma dinner dinosaur direct dirt disagree discover disease dish dismiss disorder display distance divert divide " +
        "divorce dizzy doctor document dog doll dolphin domain donate donkey donor door dose double dove draft " +
        "dragon drama drastic draw dream dress drift drill drink drip drive drop drum dry duck dumb " +
        "dune during dust dutch duty dwarf dynamic eager eagle early earn earth easily east easy echo " +
        "ecology economy edge edit educate effort egg eight either elbow elder electric elegant element elephant elevator " +
        "elite else embark embody embrace emerge emotion employ empower empty enable enact end endless endorse enemy " +
        "energy enforce engage engine enhance enjoy enlist enough enrich enroll ensure enter entire entry envelope episode " +
        "equal equip era erase erode erosion error erupt escape essay essence estate eternal ethics evidence evil " +
        "evoke evolve exact example excess exchange excite exclude excuse execute exercise exhaust exhibit exile exist exit " +
        "exotic expand expect expire explain expose express extend extra eye eyebrow fabric face faculty fade faint " +
        "faith fall false fame family famous fan fancy fantasy farm fashion fat fatal father fatigue fault " +
        "favorite feature february federal fee feed feel female fence festival fetch fever few fiber fiction field " +
        "figure file film filter final find fine finger finish fire firm first fiscal fish fit fitness " +
        "fix flag flame flash flat flavor flee flight flip float flock floor flower fluid flush fly " +
        "foam focus fog foil fold follow food foot force forest forget fork fortune forum forward fossil " +
        "foster found fox fragile frame frequent fresh friend fringe frog front frost frown frozen fruit fuel " +
        "fun funny furnace fury future gadget gain galaxy gallery game gap garage garbage garden garlic garment " +
        "gas gasp gate gather gauge gaze general genius genre gentle genuine gesture ghost giant gift giggle " +
        "ginger giraffe girl give glad glance glare glass glide glimpse globe gloom glory glove glow glue " +
        "goat goddess gold good goose gorilla gospel gossip govern gown grab grace grain grant grape grass " +
        "gravity great green grid grief grit grocery group grow grunt guard guess guide guilt guitar gun " +
        "gym habit hair half hammer hamster hand happy harbor hard harsh harvest hat have hawk hazard " +
        "head health heart heavy hedgehog height hello helmet help hen hero hidden high hill hint hip " +
        "hire history hobby hockey hold hole holiday hollow home honey hood hope horn horror horse hospital " +
        "host hotel hour hover hub huge human humble humor hundred hungry hunt hurdle hurry hurt husband " +
        "hybrid ice icon idea identify idle ignore ill illegal illness image imitate immense immune impact impose " +
        "improve impulse inch include income increase index indicate indoor industry infant inflict inform inhale inherit initial " +
        "inject injury inmate inner innocent input inquiry insane insect inside inspire install intact interest into invest " +
        "invite involve iron island isolate issue item ivory jacket jaguar jar jazz jealous jeans jelly jewel " +
        "job join joke journey joy judge juice jump jungle junior junk just kangaroo keen keep ketchup " +
        "key kick kid kidney kind kingdom kiss kit kitchen kite kitten kiwi knee knife knock know " +
        "lab label labor ladder lady lake lamp language laptop large later latin laugh laundry lava law " +
        "lawn lawsuit layer lazy leader leaf learn leave lecture left leg legal legend leisure lemon lend " +
        "length lens leopard lesson letter level liar liberty library license life lift light like limb limit " +
        "link lion liquid list little live lizard load loan lobster local lock logic lonely long loop " +
        "lottery loud lounge love loyal lucky luggage lumber lunar lunch luxury lyrics machine mad magic magnet " +
        "maid mail main major make mammal man manage mandate mango mansion manual maple marble march margin " +
        "marine market marriage mask mass master match material math matrix matter maximum maze meadow mean measure " +
        "meat mechanic medal media melody melt member memory mention menu mercy merge merit merry mesh message " +
        "metal method middle midnight milk million mimic mind minimum minor minute miracle mirror misery miss mistake " +
        "mix mixed mixture mobile model modify mom moment monitor monkey monster month moon moral more morning " +
        "mosquito mother motion motor mountain mouse move movie much muffin mule multiply muscle museum mushroom music " +
        "must mutual myself mystery myth naive name napkin narrow nasty nation nature near neck need negative " +
        "neglect neither nephew nerve nest net network neutral never news next nice night noble noise nominee " +
        "noodle normal north nose notable note nothing notice novel now nuclear number nurse nut oak obey " +
        "object oblige obscure observe obtain obvious occur ocean october odor off offer office often oil okay " +
        "old olive olympic omit once one onion online only open opera opinion oppose option orange orbit " +
        "orchard order ordinary organ orient original orphan ostrich other outdoor outer output outside oval oven over " +
        "own owner oxygen oyster ozone pact paddle page pair palace palm panda panel panic panther paper " +
        "parade parent park parrot party pass patch path patient patrol pattern pause pave payment peace peanut " +
        "pear peasant pelican pen penalty pencil people pepper perfect permit person pet phone photo phrase physical " +
        "piano picnic picture piece pig pigeon pill pilot pink pioneer pipe pistol pitch pizza place planet " +
        "plastic plate play please pledge pluck plug plunge poem poet point polar pole police pond pony " +
        "pool popular portion position possible post potato pottery poverty powder power practice praise predict prefer prepare " +
        "present pretty prevent price pride primary print priority prison private prize problem process produce profit program " +
        "project promote proof property prosper protect proud provide public pudding pull pulp pulse pumpkin punch pupil " +
        "puppy purchase purity purpose purse push put puzzle pyramid quality quantum quarter question quick quit quiz " +
        "quote rabbit raccoon race rack radar radio rail rain raise rally ramp ranch random range rapid " +
        "rare rate rather raven raw razor ready real reason rebel rebuild recall receive recipe record recycle " +
        "reduce reflect reform refuse region regret regular reject relax release relief rely remain remember remind remove " +
        "render renew rent reopen repair repeat replace report require rescue resemble resist resource response result retire " +
        "retreat return reunion reveal review reward rhythm rib ribbon rice rich ride ridge rifle right rigid " +
        "ring riot ripple risk ritual rival river road roast robot robust rocket romance roof rookie room " +
        "rose rotate rough round route royal rubber rude rug rule run runway rural sad saddle sadness " +
        "safe sail salad salmon salon salt salute same sample sand satisfy satoshi sauce sausage save say " +
        "scale scan scare scatter scene scheme school science scissors scorpion scout scrap screen script scrub sea " +
        "search season seat second secret section security seed seek segment select sell seminar senior sense sentence " +
        "series service session settle setup seven shadow shaft shallow share shed shell sheriff shield shift shine " +
        "ship shiver shock shoe shoot shop short shoulder shove shrimp shrug shuffle shy sibling sick side " +
        "siege sight sign silent silk silly silver similar simple since sing siren sister situate six size " +
        "skate sketch ski skill skin skirt skull slab slam sleep slender slice slide slight slim slogan " +
        "slot slow slush small smart smile smoke smooth snack snake snap sniff snow soap soccer social " +
        "sock soda soft solar soldier solid solution solve someone song soon sorry sort soul sound soup " +
        "source south space spare spatial spawn speak special speed spell spend sphere spice spider spike spin " +
        "spirit split spoil sponsor spoon sport spot spray spread spring spy square squeeze squirrel stable stadium " +
        "staff stage stairs stamp stand start state stay steak steel stem step stereo stick still sting " +
        "stock stomach stone stool story stove strategy street strike strong struggle student stuff stumble style subject " +
        "submit subway success such sudden suffer sugar suggest suit summer sun sunny sunset super supply supreme " +
        "sure surface surge surprise surround survey suspect sustain swallow swamp swap swarm swear sweet swift swim " +
        "swing switch sword symbol symptom syrup system table tackle tag tail talent talk tank tape target " +
        "task taste tattoo taxi teach team tell ten tenant tennis tent term test text thank that " +
        "theme then theory there they thing this thought three thrive throw thumb thunder ticket tide tiger " +
        "tilt timber time tiny tip tired tissue title toast tobacco today toddler toe together toilet token " +
        "tomato tomorrow tone tongue tonight tool tooth top topic topple torch tornado tortoise toss total tourist " +
        "toward tower town toy track trade traffic tragic train transfer trap trash travel tray treat tree " +
        "trend trial tribe trick trigger trim trip trophy trouble truck true truly trumpet trust truth try " +
        "tube tuition tumble tuna tunnel turkey turn turtle twelve twenty twice twin twist two type typical " +
        "ugly umbrella unable unaware uncle uncover under undo unfair unfold unhappy uniform unique unit universe unknown " +
        "unlock until unusual unveil update upgrade uphold upon upper upset urban urge usage use used useful " +
        "useless usual utility vacant vacuum vague valid valley valve van vanish vapor various vast vault vehicle " +
        "velvet vendor venture venue verb verify version very vessel veteran viable vibrant vicious victory video view " +
        "village vintage violin virtual virus visa visit visual vital vivid vocal voice void volcano volume vote " +
        "voyage wage wagon wait walk wall walnut want warfare warm warrior wash wasp waste water wave " +
        "way wealth weapon wear weasel weather web wedding weekend weird welcome west wet whale what wheat " +
        "wheel when where whip whisper wide width wife wild will win window wine wing wink winner " +
        "winter wire wisdom wise wish witness wolf woman wonder wood wool word work world worry worth " +
        "wrap wreck wrestle wrist write wrong yard year yellow you young youth zebra zero zone zoo";
    /** Where a version's own sealed line is kept beside what it says (no entry has a key of this name: it holds a line break). */
    static final String LINE = "\nline";

    static boolean sameContent(Map<String, Object> a, Map<String, Object> b) {
        Map<String, Object> x = new HashMap<>(a), y = new HashMap<>(b);
        x.remove(LINE); y.remove(LINE);
        return x.equals(y);
    }

    static String[] words;
    static Map<String, Integer> index = new HashMap<>();

    public static void main(String[] args) throws Exception {
        boolean history = Arrays.asList(args).contains("--history");
        String path = null;
        for (String a : args) if (!a.startsWith("--")) path = a;
        if (path == null) { System.err.println("usage: java Recover.java /path/to/eulock [--history]"); System.exit(64); }

        words = WORDS.split(" ");
        String joined = String.join("\n", words) + "\n";
        if (words.length != 2048 || !hex(sha256(joined.getBytes(StandardCharsets.UTF_8))).equals(OFFICIAL_SHA256)) {
            System.err.println("This copy of Recover.java has a damaged wordlist. Get a fresh copy.");
            System.exit(70);
        }
        for (int i = 0; i < words.length; i++) index.put(words[i], i);

        Path vault = findVaultDir(Paths.get(path));
        if (vault == null) { System.err.println("No vault/ folder with .eulock files found at or under " + path); System.exit(66); }
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(vault)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                if (Files.isRegularFile(p) && !n.startsWith(".") && n.contains(".eulock")) files.add(p);
            }
        }
        Collections.sort(files);
        Set<String> keyIds = new TreeSet<>();
        Map<Path, List<String>> lines = new LinkedHashMap<>();
        for (Path f : files) {
            // Read as bytes: a damaged file (bytes that are no text at all) must not stop the others being read.
            List<String> ls;
            try { ls = Arrays.asList(new String(Files.readAllBytes(f), StandardCharsets.UTF_8).split("\\r?\\n", -1)); }
            catch (IOException ex) { System.err.println("Could not read " + f.getFileName() + " (" + ex.getMessage() + "); going on without it."); continue; }
            lines.put(f, ls);
            for (String l : ls) { String[] p = l.trim().split(" "); if (p.length == 3 && p[0].equals("EL1")) keyIds.add(p[1]); }
        }
        System.err.println("Found " + files.size() + " vault file(s) in " + vault + ".");

        System.err.println("Type your 24 recovery words, then press Enter:");
        String typed;
        Console c = System.console();
        if (c != null) typed = c.readLine();
        else typed = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        if (typed == null) System.exit(65);

        byte[] entropy = readPhrase(typed, keyIds);
        if (entropy == null) System.exit(65);
        String keyId = hex(hkdf(entropy, "key-id", 8));
        byte[] key = hkdf(entropy, "vault-key", 32);
        Arrays.fill(entropy, (byte) 0);
        if (!keyIds.contains(keyId)) {
            System.err.println("These words are valid but they belong to a different vault (key " + keyId +
                "). This vault's key: " + keyIds);
            System.exit(65);
        }

        Map<String, List<Map<String, Object>>> versions = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (Map.Entry<Path, List<String>> e : lines.entrySet()) {
            int damaged = 0, other = 0;
            for (String l : e.getValue()) {
                String t = l.trim();
                if (t.startsWith("\uFEFF")) t = t.substring(1).trim();
                if (t.isEmpty()) continue;
                String[] p = t.split(" ");
                if (p.length != 3 || !p[0].equals("EL1")) { damaged++; continue; }
                if (!p[1].equals(keyId)) { other++; continue; }
                byte[] plain = open(key, keyId, p[2]);
                if (plain == null) { damaged++; continue; }
                Object parsed;
                try { parsed = new Json(new String(plain, StandardCharsets.UTF_8)).value(); } catch (RuntimeException | StackOverflowError ex) { damaged++; continue; }
                if (!(parsed instanceof Map)) { damaged++; continue; }
                @SuppressWarnings("unchecked") Map<String, Object> v = (Map<String, Object>) parsed;
                // what eusafe itself takes for a version: an id, a writer, a sequence number, a time
                if (str(v, "uid").trim().isEmpty() || str(v, "dev").trim().isEmpty() || !(v.get("seq") instanceof Number) || num(v, "seq") < 0 || num(v, "at") <= 0) { damaged++; continue; }
                v.put(LINE, t);
                String id = str(v, "uid") + "/" + str(v, "dev") + "/" + num(v, "seq");
                List<Map<String, Object>> known = versions.computeIfAbsent(id, k -> new ArrayList<>());
                // One identity is one version, however many files hold it. The same identity with the same content
                // on another line: one is kept (the line that sorts first). With OTHER content (a device that wrote
                // on after losing the end of its file): both are kept, in the order of their lines. The rule is
                // eusafe's own (VaultReader), so this program and the app show the same.
                boolean done = false;
                for (int k = 0; k < known.size() && !done; k++) {
                    Map<String, Object> o = known.get(k);
                    if (o.get(LINE).equals(t)) done = true;
                    else if (sameContent(o, v)) { if (t.compareTo((String) o.get(LINE)) < 0) known.set(k, v); done = true; }
                }
                if (!done) known.add(v);
            }
            if (damaged > 0 || other > 0) problems.add(e.getKey().getFileName() + ": " +
                (damaged > 0 ? damaged + " unreadable line(s) " : "") + (other > 0 ? other + " line(s) from another phrase" : ""));
        }
        Arrays.fill(key, (byte) 0);

        Map<String, List<Map<String, Object>>> byUid = new TreeMap<>();
        int count = 0;
        for (List<Map<String, Object>> vs : versions.values()) for (Map<String, Object> v : vs) { byUid.computeIfAbsent(str(v, "uid"), k -> new ArrayList<>()).add(v); count++; }
        Comparator<Map<String, Object>> order = Comparator
            .comparingLong((Map<String, Object> v) -> num(v, "at"))
            .thenComparing(v -> str(v, "dev"))
            .thenComparingLong(v -> num(v, "seq"))
            .thenComparing(v -> str(v, LINE));
        List<List<Map<String, Object>>> live = new ArrayList<>(), deleted = new ArrayList<>();
        for (List<Map<String, Object>> h : byUid.values()) {
            h.sort(order);
            (Boolean.TRUE.equals(h.get(h.size() - 1).get("deleted")) ? deleted : live).add(h);
        }
        Comparator<List<Map<String, Object>>> byTitle = Comparator.comparing(h -> str(h.get(h.size() - 1), "title").toLowerCase());
        live.sort(byTitle); deleted.sort(byTitle);

        // Where the output goes to a file or another program it is written as UTF-8, whatever this computer's
        // own setting is: a password with an accent or a sign in it must not come out as "?". In a terminal
        // the terminal's own letters are used, and if they cannot show something, that is said at the end.
        PrintStream out;
        if (System.console() == null) out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
        else {
            out = System.out;
            try { shows = java.nio.charset.Charset.forName(System.getProperty("stdout.encoding", java.nio.charset.Charset.defaultCharset().name())).newEncoder(); }
            catch (RuntimeException ex) { shows = java.nio.charset.Charset.defaultCharset().newEncoder(); }
        }
        out.println("eusafe vault " + keyId + " — " + live.size() + " entr" + (live.size() == 1 ? "y" : "ies") +
            ", " + deleted.size() + " deleted, " + count + " versions in all");
        out.println();
        for (List<Map<String, Object>> h : live) print(out, h, history);
        if (!deleted.isEmpty()) {
            out.println("=== Deleted (still recoverable: the last version before deletion is shown) ===");
            out.println();
            for (List<Map<String, Object>> h : deleted) print(out, h, true);
        }
        if (!problems.isEmpty()) {
            out.println("=== Lines that could not be read (everything else is above) ===");
            for (String p : problems) out.println("  " + p);
        }
        out.flush();
        if (lossy) System.err.println("\nSOME LETTERS OR SIGNS COULD NOT BE SHOWN IN THIS TERMINAL and appear as \"?\". " +
            "Write the output to a file instead, where they are kept exactly:  java Recover.java " + path + " > recovered.txt");
        System.exit(live.isEmpty() && deleted.isEmpty() ? 2 : 0);
    }

    static final Set<String> KNOWN = new HashSet<>(Arrays.asList("v", "uid", "dev", "seq", "at", "kind", "deleted", "title", "user",
        "password", "urls", "notes", "totp", "fields", "fav", "tags", "archived", LINE));

    static void print(PrintStream out, List<Map<String, Object>> h, boolean history) {
        Map<String, Object> cur = h.get(h.size() - 1);
        if (Boolean.TRUE.equals(cur.get("deleted"))) {
            for (int i = h.size() - 1; i >= 0; i--) if (!Boolean.TRUE.equals(h.get(i).get("deleted"))) { cur = h.get(i); break; }
        }
        out.println("## " + (str(cur, "title").isEmpty() ? "(untitled)" : seen(str(cur, "title"))) + "   [" + str(cur, "kind") + "]");
        // how it is organised (2026-12-14): a favourite, its tags, archived (out of the lists, not deleted)
        if (Boolean.TRUE.equals(cur.get("fav"))) out.println("  favourite: yes");
        if (Boolean.TRUE.equals(cur.get("archived"))) out.println("  archived: yes");
        Object tags = cur.get("tags");
        if (tags instanceof List && !((List<?>) tags).isEmpty()) {
            StringBuilder t = new StringBuilder();
            for (Object x : (List<?>) tags) { if (t.length() > 0) t.append(", "); t.append(x); }
            out.println("  tags: " + t);
        }
        field(out, "user", str(cur, "user"));
        field(out, "password", str(cur, "password"));
        Object urls = cur.get("urls");
        if (urls instanceof List) for (Object u : (List<?>) urls) field(out, "url", String.valueOf(u));
        field(out, "one-time code secret", str(cur, "totp"));
        Object fs = cur.get("fields");
        if (fs instanceof List) for (Object f : (List<?>) fs) if (f instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) f;
            field(out, String.valueOf(m.get("name")), String.valueOf(m.get("value")));
        }
        // Anything else the entry holds (written by a later eusafe than this program knows): printed as it is,
        // so that nothing in the vault is beyond the reach of the words and this file.
        for (Map.Entry<String, Object> x : cur.entrySet()) {
            if (KNOWN.contains(x.getKey()) || x.getValue() == null) continue;
            String shown = String.valueOf(x.getValue());
            if (!shown.isEmpty() && !shown.equals("[]") && !shown.equals("{}")) out.println("  (" + x.getKey() + "): " + shown);
        }
        String notes = str(cur, "notes");
        if (!notes.isEmpty()) { out.println("  notes:"); for (String l : notes.split("\n", -1)) out.println("    " + seen(l)); }
        if (history && h.size() > 1) {
            out.println("  older versions (oldest first):");
            for (int i = 0; i < h.size() - 1; i++) {
                Map<String, Object> v = h.get(i);
                out.println("    - " + new Date(num(v, "at")) + (Boolean.TRUE.equals(v.get("deleted")) ? " (deleted)" : "") +
                    ": title=" + seen(str(v, "title")) + " user=" + seen(str(v, "user")) + " password=" + seen(str(v, "password")));
            }
        }
        out.println();
    }

    static void field(PrintStream out, String name, String value) { if (!value.isEmpty()) out.println("  " + seen(name) + ": " + seen(value)); }

    /** What this terminal's letters can show (null: the output is a file, written as UTF-8, which shows everything). */
    static java.nio.charset.CharsetEncoder shows;
    static boolean lossy;
    static String seen(String s) { if (shows != null && !shows.canEncode(s)) lossy = true; return s; }

    // ---- the phrase ---------------------------------------------------------

    static byte[] readPhrase(String typed, Set<String> keyIds) throws Exception {
        List<String> tokens = new ArrayList<>();
        for (String t : typed.toLowerCase().replace("?", " qqqq ").split("[^a-z]+")) if (!t.isEmpty()) tokens.add(t);
        Integer[] idx = new Integer[tokens.size()];
        int unknown = 0;
        for (int i = 0; i < idx.length; i++) {
            idx[i] = tokens.get(i).equals("qqqq") ? null : resolve(tokens.get(i));
            if (idx[i] == null) unknown++;
        }
        if (idx.length == 24 && unknown == 0) {
            int[] w = new int[24];
            for (int i = 0; i < 24; i++) w[i] = idx[i];
            byte[] e = fromIndexes(w);
            if (e != null && keyIds.contains(hex(hkdf(e, "key-id", 8)))) return e;
        }
        // Try the usual slips, accepting only a single candidate this vault confirms.
        Map<String, byte[]> found = new LinkedHashMap<>();
        List<String> changes = new ArrayList<>();
        if (idx.length == 24 && unknown <= 1) {
            int only = -1;
            for (int i = 0; i < 24; i++) if (idx[i] == null) only = i;
            for (int p = 0; p < 24; p++) {
                if (only >= 0 && p != only) continue;
                for (int w = 0; w < 2048; w++) {
                    int[] c = new int[24];
                    for (int i = 0; i < 24; i++) c[i] = (i == p) ? w : idx[i];
                    consider(c, keyIds, found, changes, "word " + (p + 1) + " is \"" + words[w] + "\"");
                }
            }
            if (only < 0) for (int p = 0; p < 23; p++) {
                int[] c = new int[24];
                for (int i = 0; i < 24; i++) c[i] = idx[i];
                int t = c[p]; c[p] = c[p + 1]; c[p + 1] = t;
                consider(c, keyIds, found, changes, "words " + (p + 1) + " and " + (p + 2) + " were the other way round");
            }
        } else if (idx.length == 23 && unknown == 0) {
            for (int p = 0; p < 24; p++) for (int w = 0; w < 2048; w++) {
                int[] c = new int[24];
                for (int i = 0; i < 24; i++) c[i] = i < p ? idx[i] : (i == p ? w : idx[i - 1]);
                consider(c, keyIds, found, changes, "a word was missing at position " + (p + 1) + ": \"" + words[w] + "\"");
            }
        }
        if (found.size() == 1) {
            System.err.println("Fixed one slip: " + changes.get(0) + ".");
            return found.values().iterator().next();
        }
        for (int i = 0; i < idx.length; i++) if (idx[i] == null && !tokens.get(i).equals("qqqq"))
            System.err.println("Word " + (i + 1) + " \"" + tokens.get(i) + "\" is not on the list.");
        if (idx.length != 24) System.err.println("That was " + idx.length + " words; a phrase has 24.");
        System.err.println("These words do not open this vault. Check them against what you wrote down" +
            " (mark one word you can't read with ? and it will be found).");
        return null;
    }

    static void consider(int[] c, Set<String> keyIds, Map<String, byte[]> found, List<String> changes, String change) throws Exception {
        byte[] e = fromIndexes(c);
        if (e == null) return;
        String h = hex(e);
        if (keyIds.contains(hex(hkdf(e, "key-id", 8))) && !found.containsKey(h)) { found.put(h, e); changes.add(change); }
    }

    static Integer resolve(String t) {
        Integer i = index.get(t);
        if (i != null || t.length() < 4) return i;
        Integer hit = null;
        for (int k = 0; k < words.length; k++) if (words[k].startsWith(t)) { if (hit != null) return null; hit = k; }
        return hit;
    }

    static byte[] fromIndexes(int[] w) throws Exception {
        boolean[] bits = new boolean[264];
        for (int i = 0; i < 24; i++) for (int b = 0; b < 11; b++) bits[i * 11 + b] = ((w[i] >> (10 - b)) & 1) == 1;
        byte[] e = new byte[32];
        for (int i = 0; i < 256; i++) if (bits[i]) e[i / 8] |= (byte) (1 << (7 - i % 8));
        int cs = 0;
        for (int i = 0; i < 8; i++) cs = (cs << 1) | (bits[256 + i] ? 1 : 0);
        return ((sha256(e)[0] & 0xff) == cs) ? e : null;
    }

    // ---- crypto ---------------------------------------------------------------

    static byte[] hkdf(byte[] ikm, String info, int len) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("eulock/v1".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] out = new byte[len], t = new byte[0];
        int done = 0;
        for (int counter = 1; done < len; counter++) {
            mac.update(t);
            mac.update(info.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) counter);
            t = mac.doFinal();
            int n = Math.min(t.length, len - done);
            System.arraycopy(t, 0, out, done, n);
            done += n;
        }
        return out;
    }

    static byte[] open(byte[] key, String keyId, String body) {
        try {
            byte[] raw = Base64.getDecoder().decode(body);
            if (raw.length < 28) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, raw, 0, 12));
            c.updateAAD(("EL1 " + keyId).getBytes(StandardCharsets.US_ASCII));
            return c.doFinal(raw, 12, raw.length - 12);
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] sha256(byte[] b) throws Exception { return MessageDigest.getInstance("SHA-256").digest(b); }

    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x & 0xff)); return s.toString(); }

    static Path findVaultDir(Path p) throws IOException {
        for (Path c : new Path[]{p, p.resolve("vault"), p.resolve("eulock").resolve("vault")}) {
            if (Files.isDirectory(c) && c.getFileName() != null && c.getFileName().toString().equals("vault")) return c;
        }
        return null;
    }

    static String str(Map<String, Object> m, String k) { Object v = m.get(k); return v == null ? "" : String.valueOf(v); }

    static long num(Map<String, Object> m, String k) { Object v = m.get(k); return v instanceof Number ? ((Number) v).longValue() : 0L; }

    // ---- a small JSON reader (objects, arrays, strings, numbers, true/false/null) ----

    static final class Json {
        final String s; int i = 0;
        Json(String s) { this.s = s; }
        Object value() { Object v = any(); ws(); if (i != s.length()) throw new RuntimeException("trailing"); return v; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object any() {
            ws();
            if (i >= s.length()) throw new RuntimeException("end");
            char c = s.charAt(i);
            if (c == '{') {
                i++; Map<String, Object> m = new LinkedHashMap<>(); ws();
                if (s.charAt(i) == '}') { i++; return m; }
                while (true) {
                    ws(); String k = string(); ws(); expect(':'); m.put(k, any()); ws();
                    if (s.charAt(i) == ',') { i++; continue; }
                    expect('}'); return m;
                }
            }
            if (c == '[') {
                i++; List<Object> l = new ArrayList<>(); ws();
                if (s.charAt(i) == ']') { i++; return l; }
                while (true) {
                    l.add(any()); ws();
                    if (s.charAt(i) == ',') { i++; continue; }
                    expect(']'); return l;
                }
            }
            if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(st, i);
            if (n.isEmpty()) throw new RuntimeException("value");
            if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
            return Long.parseLong(n);
        }
        void expect(char c) { if (i >= s.length() || s.charAt(i) != c) throw new RuntimeException("expected " + c); i++; }
        String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: b.append(e);
                }
            }
        }
    }
}

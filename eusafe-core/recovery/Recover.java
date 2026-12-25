// eusafe RECOVERY — a single-file program that reads an eusafe vault with
// nothing but a recovery phrase and the vault's files. No eusafe app, no
// network, no libraries: any computer with Java 11 or newer.
//
//     java Recover.java /path/to/eulock            prints every entry
//     java Recover.java /path/to/eulock --history  ... and every older version
//     java Recover.java /path/to/eulock --files /path/to/an/empty/folder
//                                                  ... and writes out the files kept with entries
//
// It asks for the 24 words (numbers, commas, capitals and 4-letter
// abbreviations are fine). One wrong, missing or "?" word, or two swapped
// neighbours, is found and fixed by checking against the vault itself.
//
// It writes nothing anywhere unless --files names a folder: then the files kept
// with entries are written there, UNENCRYPTED, each under its entry's name.
// Everything else is printed to this terminal — clear the screen and the
// scrollback afterwards.
//
// Format (docs/EUSAFE.md): each line of vault/*.eulock is
//   EL1 <keyId> <base64(nonce[12] | AES-256-GCM ciphertext | tag[16])>
// with associated data "EL1 <keyId>"; key = HKDF-SHA256(phrase bytes,
// salt "eulock/v1", info "vault-key", 32); keyId = hex of the same with info
// "key-id", 8 bytes. The phrase bytes are BIP39 (English list) entropy.
//
// A file kept with an entry (docs/EUSAFE_FORMAT.md §15) is files/<id>.eufile
// beside vault/:  "EUF1" | id[16] | chunk[4, big-endian]  then pieces of
//   nonce[12] | AES-256-GCM(key, nonce, aad, plain) | tag[16]
// with aad = "EUF1" | id[16] | chunk[4] | index[8] | last[1]; the key (32 bytes,
// Base64), the name, the length and the SHA-256 are in the entry's line, under
// "files". Which files an entry has is every version's word together: for each
// file the latest statement counts ("files": put on; "nofiles": taken off;
// "erased": gone for good).
//
// A passkey (docs/EUSAFE_FORMAT.md §17) is an object of a login's "passkeys":
// its site ("rp"), its id and its private key ("key": PKCS#8, base64url). They
// are printed with the entry, the key included; the same rule of the latest
// statement ("passkeys" / "nopasskeys") says which an entry has.
//
// A vault kept with eusync (docs/EUSAFE_FORMAT.md §21) is the same folder with its lines in several files
// (<device>.eulock, <device>.2.eulock, …) and each kept file in pieces (files/<id>.eufile.0001, .0002, …):
// both are read here as they are.
//
// SHARED COLLECTIONS (docs/EUSAFE_FORMAT.md §18, §19) are in shared/<id>/*.eushare beside vault/. From the
// same 24 words come a person's two keys:  X25519 private = HKDF-Expand(PRK, "share-x25519", 32)  and an
// Ed25519 seed ("share-ed25519"). A key line  ESK1 <id> <kid> <handed> <sealed body> <outer signature>  hands
// the collection's key K to each member: handed = eph[32] then slots of mark[8] | nonce[12] | AES-GCM(K) | tag;
// a member's slot is found and opened with HKDF-SHA256(X25519(theirs, eph), salt "eusafe-share v1",
// "handed" | id[16] | eph | their public key, 40) = wrap key[32] | mark[8]. An entry line
// ESL1 <id> <kid> <sealed>  opens with HKDF-Expand(HMAC("eusafe-share v1", K), "line-key") to
// signature[64] | one version as JSON, signed by the member it names in "by". This program opens every
// collection these words were handed a key of, checks every signature WHERE THIS JAVA CAN (Ed25519 needs
// Java 15 or newer; on an older one it says that who wrote what was not checked), and prints them after the vault.
// What it cannot open it names: a collection none of whose keys was handed to these words.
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
        x.remove(GEN); y.remove(GEN); x.remove(HASH); y.remove(HASH);
        return x.equals(y);
    }

    static String[] words;
    static Map<String, Integer> index = new HashMap<>();

    public static void main(String[] args) throws Exception {
        boolean history = Arrays.asList(args).contains("--history");
        String path = null, filesOut = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--files")) { if (i + 1 < args.length) filesOut = args[++i]; else { System.err.println("--files needs a folder to write into"); System.exit(64); } }
            else if (!args[i].startsWith("--")) path = args[i];
        }
        if (path == null) { System.err.println("usage: java Recover.java /path/to/eulock [--history] [--files /folder/to/write/them/into]"); System.exit(64); }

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

        // The words are read WITHOUT showing them where this Java has a terminal to ask (2026-12-25): what is typed
        // at a prompt stays on the screen and in the terminal's scroll-back for whoever looks next. Where there is
        // none (the words are piped in, or this Java gives no console), they are read as they come, and that is said.
        String typed;
        Console c = System.console();
        char[] hidden = null;
        if (c != null) {
            // (the prompt on the error stream, as every word this program says that is not the vault: the output may be sent to a file)
            System.err.println("Type your 24 recovery words, then press Enter (they are NOT shown as you type):");
            try { hidden = c.readPassword(); }
            catch (RuntimeException ex) { hidden = null; c = null; }
        }
        if (c != null) {
            typed = hidden == null ? null : new String(hidden);
            if (hidden != null) Arrays.fill(hidden, ' ');
        } else {
            System.err.println("Type your 24 recovery words, then press Enter.");
            System.err.println("(This terminal gives no way to hide them: THEY WILL SHOW AS YOU TYPE. Clear the screen and its scroll-back afterwards.)");
            typed = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        }
        if (typed == null) System.exit(65);

        byte[] entropy = readPhrase(typed, keyIds);
        if (entropy == null) System.exit(65);
        String keyId = hex(hkdf(entropy, "key-id", 8));
        byte[] key = hkdf(entropy, "vault-key", 32);
        byte[] xPriv = hkdf(entropy, "share-x25519", 32);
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
        blobs = vault.resolveSibling("files");
        if (filesOut != null) {
            outDir = Paths.get(filesOut);
            try { Files.createDirectories(outDir); } catch (IOException ex) { System.err.println("Cannot make the folder " + filesOut + " (" + ex.getMessage() + ")."); System.exit(73); }
        }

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
        out.println("eusafe vault " + keyId + ": " + live.size() + " entr" + (live.size() == 1 ? "y" : "ies") +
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
        printShared(out, vault.resolveSibling("shared"), xPriv, byUid, history);
        Arrays.fill(xPriv, (byte) 0);
        if (filesSeen > 0) {
            out.println("=== Files kept with entries ===");
            out.println("  " + filesSeen + " named by entries; " + filesMissing + " of them not in this folder's files/" + (filesBad > 0 ? "; " + filesBad + " there but damaged or cut off" : "") + ".");
            if (outDir != null) out.println("  " + filesWritten + " written, UNENCRYPTED, under " + outDir.toAbsolutePath() + ". Delete them when you are done with them.");
            else out.println("  To write them out:  java Recover.java " + path + " --files /an/empty/folder");
        }
        out.flush();
        if (lossy) System.err.println("\nSOME LETTERS OR SIGNS COULD NOT BE SHOWN IN THIS TERMINAL and appear as \"?\". " +
            "Write the output to a file instead, where they are kept exactly:  java Recover.java " + path + " > recovered.txt");
        System.exit(live.isEmpty() && deleted.isEmpty() && sharedEntries == 0 ? 2 : 0);
    }

    // ---- shared collections (docs/EUSAFE_FORMAT.md §18, §19) ---------------------

    static int sharedEntries = 0;
    /** Every id a collection holds, with where: for the note on ids that stand in more than one place. */
    static final Map<String, List<String>> places = new TreeMap<>();
    static final byte[] SHARE_SALT = "eusafe-share v1".getBytes(StandardCharsets.US_ASCII);

    static byte[] cat(byte[]... parts) {
        int n = 0; for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n]; int at = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, out, at, p.length); at += p.length; }
        return out;
    }
    static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    static byte[] unhex(String s) { byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); return b; }
    static byte[] hmac(byte[] key, byte[] msg) throws Exception { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return m.doFinal(msg); }
    static byte[] expand(byte[] prk, byte[] info, int len) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] out = new byte[len], t = new byte[0];
        int done = 0;
        for (int counter = 1; done < len; counter++) {
            mac.update(t); mac.update(info); mac.update((byte) counter); t = mac.doFinal();
            int n = Math.min(t.length, len - done); System.arraycopy(t, 0, out, done, n); done += n;
        }
        return out;
    }
    /** base64url without padding, and only the one spelling of its bytes; null otherwise. */
    static byte[] unb64u(String s) {
        try { byte[] b = Base64.getUrlDecoder().decode(s); return Base64.getUrlEncoder().withoutPadding().encodeToString(b).equals(s) ? b : null; } catch (RuntimeException e) { return null; }
    }
    /** Standard base64, padded, and only the one spelling of its bytes; null otherwise. */
    static byte[] unb64(String s) {
        try { byte[] b = Base64.getDecoder().decode(s); return Base64.getEncoder().encodeToString(b).equals(s) ? b : null; } catch (RuntimeException e) { return null; }
    }
    static byte[] gcmOpen(byte[] key, byte[] nonce, byte[] aad, byte[] box, int off, int len) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            c.updateAAD(aad);
            return c.doFinal(box, off, len);
        } catch (Exception e) { return null; }
    }

    /** X25519 (RFC 7748) with the JDK's own (Java 11 and newer); null when the point is refused. */
    static byte[] x25519(byte[] priv, byte[] pub) {
        try {
            java.security.KeyFactory kf = java.security.KeyFactory.getInstance("X25519");
            java.security.PrivateKey sk = kf.generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(cat(unhex("302e020100300506032b656e04220420"), priv)));
            java.security.PublicKey pk = kf.generatePublic(new java.security.spec.X509EncodedKeySpec(cat(unhex("302a300506032b656e032100"), pub)));
            javax.crypto.KeyAgreement ka = javax.crypto.KeyAgreement.getInstance("X25519");
            ka.init(sk); ka.doPhase(pk, true);
            return ka.generateSecret();
        } catch (Exception e) { return null; }
    }

    /** Set when this Java has no Ed25519 (older than 15): signatures are then not checked, and that is said. */
    static boolean unsigned = false;

    /** An Ed25519 signature (RFC 8032): TRUE holds, FALSE does not, null when this Java cannot check. */
    static Boolean edVerify(byte[] pub, byte[] msg, byte[] sig) {
        if (pub == null || pub.length != 32 || sig == null || sig.length != 64) return Boolean.FALSE;
        try {
            java.security.KeyFactory kf = java.security.KeyFactory.getInstance("Ed25519");
            java.security.PublicKey pk = kf.generatePublic(new java.security.spec.X509EncodedKeySpec(cat(unhex("302a300506032b6570032100"), pub)));
            java.security.Signature s = java.security.Signature.getInstance("Ed25519");
            s.initVerify(pk); s.update(msg);
            return s.verify(sig);
        } catch (java.security.NoSuchAlgorithmException e) { unsigned = true; return null; }
        catch (Exception e) { return Boolean.FALSE; }
    }

    static final class KeyLine {
        String line, hash, kid; byte[] k, lineKey; Map<String, Object> body; long n; List<String> prev = new ArrayList<>(); Set<String> members = new LinkedHashSet<>();
        List<String> names = new ArrayList<>();
    }

    /** A key line that opens with [k] and holds, or null. */
    static KeyLine keyLine(String cid, String line, String[] p, byte[] k) throws Exception {
        byte[] prk = hmac(SHARE_SALT, k);
        if (!hex(expand(prk, ascii("key-id"), 8)).equals(p[2])) return null;
        byte[] raw = unb64(p[4]);
        if (raw == null || raw.length < 12 + 16 + 64) return null;
        byte[] plain = gcmOpen(expand(prk, ascii("control-key"), 32), Arrays.copyOfRange(raw, 0, 12), ascii("ESK1 " + cid + " " + p[2] + " " + p[3]), raw, 12, raw.length - 12);
        if (plain == null || plain.length < 64) return null;
        byte[] sig = Arrays.copyOfRange(plain, 0, 64), body = Arrays.copyOfRange(plain, 64, plain.length);
        Object parsed;
        try { parsed = new Json(new String(body, StandardCharsets.UTF_8)).value(); } catch (RuntimeException | StackOverflowError ex) { return null; }
        Map<String, Object> b = castMap(parsed);
        if (b == null) return null;
        byte[] owner = unb64u(str(b, "owner")), salt = unb64u(str(b, "salt")), csign = unb64u(str(b, "csign"));
        if (owner == null || owner.length != 32 || salt == null || csign == null || csign.length != 32) return null;
        // the collection's id is a hash of its owner's key: nobody else can make a key line for it
        if (!hex(Arrays.copyOfRange(sha256(cat(ascii("eusafe-share id v1"), new byte[1], owner, salt)), 0, 16)).equals(cid)) return null;
        if (Boolean.FALSE.equals(edVerify(owner, cat(ascii("eusafe-share key v1"), new byte[1], ascii(cid + " " + p[2] + " " + p[3]), new byte[1], body), sig))) return null;
        if (Boolean.FALSE.equals(edVerify(csign, cat(ascii("eusafe-share outer v1"), new byte[1], ascii(p[0] + " " + p[1] + " " + p[2] + " " + p[3] + " " + p[4])), unb64(p[5])))) return null;
        KeyLine kl = new KeyLine();
        kl.line = line; kl.hash = hex(sha256(ascii(line))); kl.kid = p[2]; kl.k = k; kl.lineKey = expand(prk, ascii("line-key"), 32); kl.body = b; kl.n = num(b, "n");
        if (kl.n < 1) return null;
        if (b.get("prev") instanceof List) for (Object o : (List<?>) b.get("prev")) kl.prev.add(String.valueOf(o));
        for (Map<String, Object> m : maps(b.get("members"))) { if (!kl.members.add(str(m, "e"))) return null; kl.names.add(str(m, "name").isEmpty() ? "(no name)" : str(m, "name")); }
        if (kl.members.isEmpty() || kl.members.size() > 64 || !kl.members.contains(str(b, "owner"))) return null;
        return kl;
    }

    static void printShared(PrintStream out, Path shared, byte[] xPriv, Map<String, List<Map<String, Object>>> vaultEntries, boolean history) throws Exception {
        if (!Files.isDirectory(shared)) return;
        byte[] base = new byte[32]; base[0] = 9;
        byte[] xPub = x25519(xPriv, base);
        List<Path> dirs = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(shared)) { for (Path d : ds) if (Files.isDirectory(d) && isId(d.getFileName().toString())) dirs.add(d); }
        Collections.sort(dirs);
        List<String> closedToMe = new ArrayList<>();
        for (Path d : dirs) {
            String cid = d.getFileName().toString();
            Set<String> lines = new LinkedHashSet<>();
            List<Path> fs = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(d)) { for (Path f : ds) { String n = f.getFileName().toString(); if (Files.isRegularFile(f) && !n.startsWith(".") && n.contains(".eushare")) fs.add(f); } }
            Collections.sort(fs);
            for (Path f : fs) {
                try { for (String l : new String(Files.readAllBytes(f), StandardCharsets.UTF_8).split("\\r?\\n", -1)) { String t = l.trim(); if (t.startsWith("\uFEFF")) t = t.substring(1).trim(); if (!t.isEmpty() && !t.startsWith("eusafe-share ")) lines.add(t); } }
                catch (IOException ex) { System.err.println("Could not read " + f + " (" + ex.getMessage() + "); going on without it."); }
            }
            // ---- the keys: those handed to these words, then those every opened key line carries of earlier ones
            Map<String, byte[]> ks = new HashMap<>();
            Map<String, KeyLine> valid = new LinkedHashMap<>();
            List<String[]> keyLines = new ArrayList<>(), entryLines = new ArrayList<>();
            Map<String[], String> text = new IdentityHashMap<>();
            int refused = 0, later = 0;
            for (String l : lines) {
                String[] p = l.split(" ");
                if (p[0].equals("ESK1") && p.length == 6 && p[1].equals(cid)) { keyLines.add(p); text.put(p, l); }
                else if (p[0].equals("ESL1") && p.length == 4 && p[1].equals(cid)) { entryLines.add(p); text.put(p, l); }
                else if (p[0].matches("ES[KL][0-9]+")) later++;
                else refused++;
            }
            if (xPub != null) for (String[] p : keyLines) {
                byte[] handed = unb64(p[3]);
                if (handed == null || handed.length < 32 + 68 || (handed.length - 32) % 68 != 0) continue;
                byte[] eph = Arrays.copyOfRange(handed, 0, 32);
                byte[] s = x25519(xPriv, eph);
                if (s == null) continue;
                boolean zero = true; for (byte x : s) if (x != 0) zero = false;
                if (zero) continue;
                byte[] okm = expand(hmac(SHARE_SALT, s), cat(ascii("handed"), unhex(cid), eph, xPub), 40);
                for (int at = 32; at + 68 <= handed.length; at += 68) {
                    if (!Arrays.equals(Arrays.copyOfRange(handed, at, at + 8), Arrays.copyOfRange(okm, 32, 40))) continue;
                    byte[] k = gcmOpen(Arrays.copyOfRange(okm, 0, 32), Arrays.copyOfRange(handed, at + 8, at + 20), ascii("ESK1 " + cid + " " + p[2]), handed, at + 20, 48);
                    if (k != null && k.length == 32) ks.put(p[2], k);
                }
            }
            for (boolean more = true; more; ) {
                more = false;
                for (String[] p : keyLines) {
                    String l = text.get(p);
                    byte[] k = ks.get(p[2]);
                    if (k == null || valid.values().stream().anyMatch(v -> v.line.equals(l))) continue;
                    KeyLine kl = keyLine(cid, l, p, k);
                    if (kl == null) { ks.remove(p[2]); continue; }
                    valid.put(kl.hash, kl); more = true;
                    Map<String, Object> old = castMap(kl.body.get("old"));
                    if (old != null) for (Map.Entry<String, Object> e : old.entrySet()) { byte[] ok = unb64u(String.valueOf(e.getValue())); if (ok != null && ok.length == 32 && !ks.containsKey(e.getKey())) ks.put(e.getKey(), ok); }
                }
            }
            if (valid.isEmpty()) { closedToMe.add(cid + ": " + lines.size() + " line(s), no key of it was handed to these words"); continue; }
            // ---- what the collection is now: the newest key line no other names
            Set<String> named = new HashSet<>();
            for (KeyLine kl : valid.values()) named.addAll(kl.prev);
            KeyLine tip = null; int heads = 0;
            for (KeyLine kl : valid.values()) if (!named.contains(kl.hash)) { heads++; if (tip == null || kl.n > tip.n || (kl.n == tip.n && kl.hash.compareTo(tip.hash) > 0)) tip = kl; }
            if (tip == null) { closedToMe.add(cid + ": its key lines name each other in a circle; not read"); continue; }
            Map<String, KeyLine> byKid = new HashMap<>();
            for (KeyLine kl : valid.values()) byKid.put(kl.kid, kl);
            int notForMe = 0;
            for (String[] p : keyLines) { String l = text.get(p); if (valid.values().stream().noneMatch(v -> v.line.equals(l))) notForMe++; }
            // ---- the entry lines: opened, signed by a member of the key they were written under
            List<Map<String, Object>> opened = new ArrayList<>();
            Map<String, Map<String, Object>> byHash = new HashMap<>();
            for (String[] p : entryLines) {
                String l = text.get(p);
                KeyLine kl = byKid.get(p[2]);
                byte[] raw = kl == null ? null : unb64(p[3]);
                if (raw == null || raw.length < 12 + 16 + 64) { refused++; continue; }
                byte[] plain = gcmOpen(kl.lineKey, Arrays.copyOfRange(raw, 0, 12), ascii("ESL1 " + cid + " " + p[2]), raw, 12, raw.length - 12);
                if (plain == null || plain.length < 64) { refused++; continue; }
                byte[] json = Arrays.copyOfRange(plain, 64, plain.length);
                Object parsed;
                try { parsed = new Json(new String(json, StandardCharsets.UTF_8)).value(); } catch (RuntimeException | StackOverflowError ex) { refused++; continue; }
                Map<String, Object> v = castMap(parsed);
                if (v == null || str(v, "uid").trim().isEmpty() || str(v, "dev").trim().isEmpty() || !(v.get("seq") instanceof Number) || num(v, "seq") < 0 || num(v, "at") <= 0) { refused++; continue; }
                String by = str(v, "by");
                if (!kl.members.contains(by)) { refused++; continue; }
                if (Boolean.FALSE.equals(edVerify(unb64u(by), cat(ascii("eusafe-share line v1"), new byte[1], ascii(cid + " " + p[2]), new byte[1], json), Arrays.copyOfRange(plain, 0, 64)))) { refused++; continue; }
                v.put(LINE, l); v.put(GEN, kl.n); v.put(HASH, hex(sha256(ascii(l))));
                opened.add(v); byHash.put((String) v.get(HASH), v);
            }
            // ---- someone removed: of theirs, only the lines the owner had seen (and those before them) count
            List<Map<String, Object>> closed = new ArrayList<>();
            for (KeyLine kl : valid.values()) closed.addAll(maps(kl.body.get("closed")));
            Map<String, List<Map<String, Object>>> versions = new LinkedHashMap<>();
            for (Map<String, Object> v : opened) {
                boolean counts = true;
                for (Map<String, Object> c : closed) {
                    if (!str(c, "e").equals(str(v, "by")) || num(c, "until") < num(v, GEN)) continue;
                    Map<String, Object> hs = castMap(c.get("heads"));
                    Object mine = hs == null ? null : hs.get(str(v, "dev"));
                    boolean reached = false;
                    if (mine instanceof List) for (Object h : (List<?>) mine) {
                        String cur = String.valueOf(h);
                        for (int guard = 0; !cur.isEmpty() && guard < 1_000_000; guard++) {
                            if (cur.equals(v.get(HASH))) { reached = true; break; }
                            Map<String, Object> at = byHash.get(cur);
                            if (at == null || !str(at, "by").equals(str(v, "by")) || !str(at, "dev").equals(str(v, "dev"))) break;
                            cur = str(at, "prev");
                        }
                        if (reached) break;
                    }
                    if (!reached) { counts = false; break; }
                }
                if (!counts) { refused++; continue; }
                String id = str(v, "uid") + "/" + str(v, "dev") + "/" + num(v, "seq");
                List<Map<String, Object>> known = versions.computeIfAbsent(id, k -> new ArrayList<>());
                boolean done = false;
                for (int k = 0; k < known.size() && !done; k++) {
                    Map<String, Object> o = known.get(k);
                    if (sameContent(o, v)) { if (((String) v.get(LINE)).compareTo((String) o.get(LINE)) < 0) known.set(k, v); done = true; }
                }
                if (!done) known.add(v);
            }
            Map<String, List<Map<String, Object>>> byUid = new TreeMap<>();
            for (List<Map<String, Object>> vs : versions.values()) for (Map<String, Object> v : vs) byUid.computeIfAbsent(str(v, "uid"), k -> new ArrayList<>()).add(v);
            Comparator<Map<String, Object>> order = Comparator.comparingLong((Map<String, Object> v) -> num(v, "at")).thenComparing(v -> str(v, "dev")).thenComparingLong(v -> num(v, "seq")).thenComparing(v -> str(v, LINE));
            List<List<Map<String, Object>>> live = new ArrayList<>(), deleted = new ArrayList<>();
            for (List<Map<String, Object>> h : byUid.values()) { h.sort(order); (Boolean.TRUE.equals(h.get(h.size() - 1).get("deleted")) ? deleted : live).add(h); }
            Comparator<List<Map<String, Object>>> byTitle = Comparator.comparing(h -> str(h.get(h.size() - 1), "title").toLowerCase());
            live.sort(byTitle); deleted.sort(byTitle);
            sharedEntries += live.size() + deleted.size();
            for (Map.Entry<String, List<Map<String, Object>>> en : byUid.entrySet()) {
                List<Map<String, Object>> h = en.getValue();
                places.computeIfAbsent(en.getKey(), k -> new ArrayList<>()).add("the shared collection " + (str(tip.body, "name").isEmpty() ? "(no name)" : str(tip.body, "name")) + " [" + cid + "], as \"" + str(h.get(h.size() - 1), "title") + "\"");
            }
            // what this vault's owner said of it (its "share" entry in the vault): joined, declined, left, or nothing yet
            List<Map<String, Object>> rec = vaultEntries.get("share-" + cid);
            String said = "";
            if (rec != null && !Boolean.TRUE.equals(rec.get(rec.size() - 1).get("deleted"))) for (Map<String, Object> f : maps(rec.get(rec.size() - 1).get("fields"))) if (str(f, "name").equals("State")) said = str(f, "value");
            String ownerName = "";
            { int i = 0; for (String e : tip.members) { if (e.equals(str(tip.body, "owner"))) ownerName = tip.names.get(i); i++; } }
            out.println("=== Shared collection: " + seen(str(tip.body, "name").isEmpty() ? "(no name)" : str(tip.body, "name")) + "   [" + cid + "] ===");
            out.println("  made by " + seen(ownerName) + "; in it: " + seen(String.join(", ", tip.names)));
            out.println("  " + live.size() + " entr" + (live.size() == 1 ? "y" : "ies") + ", " + deleted.size() + " deleted" +
                (said.isEmpty() ? "; not answered in this vault (never joined)" : "; in this vault: " + said));
            if (notForMe > 0) out.println("  " + notForMe + " key line(s) here were not handed to these words: a newer key you were not given (you were removed), or lines that are not the owner's. What is below is what these words open.");
            if (heads > 1) out.println("  Its owner changed it on two devices apart and had not joined the two yet: the newer is shown.");
            if (later > 0) out.println("  " + later + " line(s) are of a later eusafe's format and were not read.");
            if (refused > 0) out.println("  " + refused + " line(s) were not taken: damaged, not signed by a member, or written by someone after they were removed.");
            out.println();
            for (List<Map<String, Object>> h : live) { print(out, h, history); by(out, h, tip, valid); }
            if (!deleted.isEmpty()) {
                out.println("  --- deleted in this collection (the last version before deletion is shown) ---");
                out.println();
                for (List<Map<String, Object>> h : deleted) { print(out, h, true); by(out, h, tip, valid); }
            }
        }
        // AN ENTRY IS (PLACE, ID): an id that stands in more than one place was written to meet (ids are 128 random
        // bits). Everything is printed above, each under its own place; here it is said which, so that nobody takes
        // one for the other. eusafe itself shows the vault's own, or the one the vault says it moved there, or neither.
        List<String> met = new ArrayList<>();
        for (Map.Entry<String, List<String>> en : places.entrySet()) {
            List<String> at = new ArrayList<>();
            List<Map<String, Object>> own = vaultEntries.get(en.getKey());
            if (own != null) at.add("your own vault, as \"" + str(own.get(own.size() - 1), "title") + "\"");
            at.addAll(en.getValue());
            if (at.size() > 1) met.add("  id " + en.getKey() + " is in " + seen(String.join("; and in ", at)));
        }
        if (!met.isEmpty()) {
            out.println("=== The same id in more than one place ===");
            out.println("  Ids never meet by chance: where one does, somebody wrote an entry to stand in for another.");
            out.println("  Each is printed above under its own place. Trust the one in your own vault, or in the collection you put it in.");
            for (String m : met) out.println(m);
            out.println();
        }
        if (!closedToMe.isEmpty()) {
            out.println("=== Shared collections these words do not open ===");
            for (String c : closedToMe) out.println("  " + c);
            out.println("  (Each is sealed for its members only. If one should be yours, its owner has not added you, or added a different code.)");
            out.println();
        }
        if (unsigned) {
            out.println("=== NOT CHECKED: who wrote what in the shared collections ===");
            out.println("  This Java is older than 15 and has no Ed25519. Every line above was opened with a key only the members hold,");
            out.println("  but a member could have written a line in another member's name, and a removed member's later lines may be shown.");
            out.println("  Run this program with Java 15 or newer to have every signature checked.");
            out.println();
        }
    }

    /** Who wrote the version shown, by the name the collection gives them. */
    static void by(PrintStream out, List<Map<String, Object>> h, KeyLine tip, Map<String, KeyLine> valid) {
        String by = str(h.get(h.size() - 1), "by"), name = "";
        for (KeyLine kl : valid.values()) { int i = 0; for (String e : kl.members) { if (e.equals(by) && name.isEmpty()) name = kl.names.get(i); i++; } }
        out.println("  (last written by " + seen(name.isEmpty() ? "a member" : name) + ")");
        out.println();
    }

    static final String GEN = "\u0000gen", HASH = "\u0000hash";

    static final Set<String> KNOWN = new HashSet<>(Arrays.asList("v", "uid", "dev", "seq", "at", "kind", "deleted", "title", "user",
        "password", "urls", "notes", "totp", "fields", "fav", "tags", "archived", "files", "nofiles", "erased", "passkeys", "nopasskeys", LINE,
        "by", "prev", "\u0000gen", "\u0000hash"));

    // ---- files kept with entries ----------------------------------------------

    static Path blobs, outDir;
    static int filesSeen, filesMissing, filesBad, filesWritten;

    static List<Map<String, Object>> maps(Object o) {
        List<Map<String, Object>> r = new ArrayList<>();
        if (o instanceof List) for (Object x : (List<?>) o) if (x instanceof Map) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) x; r.add(m); }
        return r;
    }

    static boolean isId(String s) { return s.matches("[0-9a-f]{32}"); }

    /** The latest statement about each file of an entry (eusafe's FileSet): {at, by, off, ref}, and the ids erased for good. */
    static void filesOf(List<Map<String, Object>> h, Map<String, Object[]> last, Map<String, Map<String, Object>> known, Set<String> erased) {
        for (Map<String, Object> v : h) {
            for (Map<String, Object> r : maps(v.get("files"))) {
                String id = str(r, "id"); if (!isId(id)) continue;
                long at = num(r, "at") > 0 ? num(r, "at") : num(v, "at"); String by = str(r, "by").isEmpty() ? str(v, "dev") : str(r, "by");
                if (later(at, by, false, last.get(id))) last.put(id, new Object[]{at, by, false, r});
                known.put(id, r);
            }
            for (Map<String, Object> g : maps(v.get("nofiles"))) {
                String id = str(g, "id"); if (!isId(id)) continue;
                long at = num(g, "at") > 0 ? num(g, "at") : num(v, "at"); String by = str(g, "by").isEmpty() ? str(v, "dev") : str(g, "by");
                if (later(at, by, true, last.get(id))) last.put(id, new Object[]{at, by, true, null});
            }
            for (Map<String, Object> e : maps(v.get("erased"))) if (isId(str(e, "id"))) erased.add(str(e, "id"));
        }
    }

    /**
     * The passkeys of an entry (docs/EUSAFE_FORMAT.md §17). Like its files, which passkeys an entry has is every
     * version's word together: for each passkey the latest statement counts ("passkeys": on; "nopasskeys": taken
     * off). Each is printed with its site, account, id and its PRIVATE KEY (PKCS#8, base64url), which is what
     * signs in: with it and the id any passkey program can be given the passkey back. Those taken off are printed
     * too, marked, so that nothing in the vault is beyond the reach of the words and this file.
     */
    static void printPasskeys(PrintStream out, List<Map<String, Object>> h) {
        Map<String, Object[]> last = new LinkedHashMap<>(); Map<String, Map<String, Object>> known = new HashMap<>();
        for (Map<String, Object> v : h) {
            for (Map<String, Object> r : maps(v.get("passkeys"))) {
                String id = str(r, "id"); if (!id.matches("[A-Za-z0-9_-]{1,1400}")) continue;
                long at = num(r, "at") > 0 ? num(r, "at") : num(v, "at"); String by = str(r, "by").isEmpty() ? str(v, "dev") : str(r, "by");
                if (later(at, by, false, last.get(id))) last.put(id, new Object[]{at, by, false, r});
                known.put(id, r);
            }
            for (Map<String, Object> g : maps(v.get("nopasskeys"))) {
                String id = str(g, "id"); if (!id.matches("[A-Za-z0-9_-]{1,1400}")) continue;
                long at = num(g, "at") > 0 ? num(g, "at") : num(v, "at"); String by = str(g, "by").isEmpty() ? str(v, "dev") : str(g, "by");
                if (later(at, by, true, last.get(id))) last.put(id, new Object[]{at, by, true, null});
            }
        }
        for (Map.Entry<String, Object[]> e : last.entrySet()) {
            boolean off = (Boolean) e.getValue()[2];
            Map<String, Object> r = off ? known.get(e.getKey()) : castMap(e.getValue()[3]);
            if (r == null) continue;
            out.println("  passkey" + (off ? " (removed in eusafe, still kept)" : "") + ": for " + seen(str(r, "rp")) + (str(r, "user").isEmpty() ? "" : ", account " + seen(str(r, "user"))));
            out.println("    credential id (base64url): " + e.getKey());
            if (!str(r, "uh").isEmpty()) out.println("    user handle (base64url): " + str(r, "uh"));
            out.println("    private key (ES256, PKCS#8, base64url): " + str(r, "key"));
        }
    }

    @SuppressWarnings("unchecked") static Map<String, Object> castMap(Object o) { return o instanceof Map ? (Map<String, Object>) o : null; }

    static boolean later(long at, String by, boolean off, Object[] b) {
        if (b == null) return true;
        long bat = (Long) b[0]; int c = by.compareTo((String) b[1]);
        return at > bat || (at == bat && (c > 0 || (c == 0 && off && !(Boolean) b[2])));
    }

    static String sizeWords(long n) {
        if (n < 0) return "size not known";
        if (n < 1024) return n + (n == 1 ? " byte" : " bytes");
        double x = n < 1024 * 1024 ? n / 1024.0 : n < 1024L * 1024 * 1024 ? n / (1024.0 * 1024) : n / (1024.0 * 1024 * 1024);
        String u = n < 1024 * 1024 ? " KB" : n < 1024L * 1024 * 1024 ? " MB" : " GB";
        String t = x >= 100 ? String.format(Locale.ROOT, "%.0f", x) : String.format(Locale.ROOT, "%.1f", x);
        return (t.endsWith(".0") ? t.substring(0, t.length() - 2) : t) + u;
    }

    /** A name that is safe as one part of a path on any disk. */
    static String safeName(String s, String or) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(c < ' ' || c == 127 || "/\\:*?\"<>|".indexOf(c) >= 0 ? '_' : c);
        String n = b.toString().trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.length() > 120) n = n.substring(0, 60) + n.substring(n.length() - 60);
        return n.isEmpty() ? or : n;
    }

    /** [name] under [dir]; where this system cannot spell the name (a terminal set to plain ASCII), with _ for what it cannot. */
    static Path child(Path dir, String name) {
        try { return dir.resolve(name); }
        catch (java.nio.file.InvalidPathException ex) {
            StringBuilder b = new StringBuilder();
            for (char c : name.toCharArray()) b.append(c < 127 ? c : '_');
            return dir.resolve(b.toString());
        }
    }

    static void printFiles(PrintStream out, List<Map<String, Object>> h, String title) {
        Map<String, Object[]> last = new TreeMap<>(); Map<String, Map<String, Object>> known = new HashMap<>(); Set<String> erased = new TreeSet<>();
        filesOf(h, last, known, erased);
        if (last.isEmpty() && erased.isEmpty()) return;
        List<Map<String, Object>> on = new ArrayList<>(), off = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : last.entrySet()) {
            if (erased.contains(e.getKey())) continue;
            if (!(Boolean) e.getValue()[2]) { @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) e.getValue()[3]; on.add(r); }
            else if (known.containsKey(e.getKey())) off.add(known.get(e.getKey()));
        }
        Comparator<Map<String, Object>> byAdded = Comparator.comparingLong((Map<String, Object> r) -> num(r, "added")).thenComparing(r -> str(r, "id"));
        on.sort(byAdded); off.sort(byAdded);
        if (!on.isEmpty()) { out.println("  files:"); for (Map<String, Object> r : on) fileLine(out, r, title, null); }
        if (!off.isEmpty()) { out.println("  files taken off this entry (still kept):"); for (Map<String, Object> r : off) fileLine(out, r, title, "taken off"); }
        for (String id : erased) if (known.containsKey(id)) out.println("  file erased for good (only its name is left): " + seen(str(known.get(id), "name")));
    }

    static void fileLine(PrintStream out, Map<String, Object> r, String title, String sub) {
        filesSeen++;
        String name = str(r, "name").isEmpty() ? "file" : str(r, "name");
        long size = r.get("size") instanceof Number ? num(r, "size") : -1;
        Path blob = blobs.resolve(str(r, "id") + ".eufile");
        final List<Path> pieces = Files.isRegularFile(blob) ? Collections.singletonList(blob) : piecesOf(blob);
        String state;
        if (pieces.isEmpty()) { filesMissing++; state = "NOT in this folder (its sealed file " + blob.getFileName() + " is missing: it never arrived here, or was lost)"; }
        else if (outDir == null) state = "in the folder";
        else {
            Path dir = child(outDir, safeName(title, "untitled"));
            if (sub != null) dir = dir.resolve(sub);
            Path target = null, part = null;
            try {
                Files.createDirectories(dir);
                String n = safeName(name, "file");
                target = child(dir, n);
                n = target.getFileName().toString();
                for (int k = 2; Files.exists(target); k++) { int dot = n.lastIndexOf('.'); target = dir.resolve(dot > 0 ? n.substring(0, dot) + " (" + k + ")" + n.substring(dot) : n + " (" + k + ")"); }
                part = dir.resolve("." + target.getFileName() + ".part");
                try (InputStream in = new BufferedInputStream(joined(pieces), 1 << 16); OutputStream o = new BufferedOutputStream(Files.newOutputStream(part), 1 << 16)) {
                    try { Files.setPosixFilePermissions(part, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException | IOException ex) { /* a disk without such permissions */ }
                    openBlob(r, in, o);
                }
                Files.move(part, target);
                filesWritten++;
                state = "written to " + target;
            } catch (Exception ex) {
                if (part != null) try { Files.deleteIfExists(part); } catch (IOException ignored) { }
                if (ex instanceof BadBlob) { filesBad++; state = "in the folder but NOT WRITTEN: " + ex.getMessage(); }
                else state = "NOT WRITTEN (" + ex.getMessage() + ")";
            }
        }
        out.println("    - " + seen(name) + " (" + sizeWords(size) + (num(r, "added") > 0 ? ", added " + new Date(num(r, "added")) : "") + "): " + state);
    }

    static final class BadBlob extends Exception { BadBlob(String m) { super(m); } }

    /** A kept file in a vault eusync carries: <id>.eufile.0001, .0002, … in order (none, or all empty: not here, or erased). */
    static List<Path> piecesOf(Path blob) {
        List<Path> out = new ArrayList<>();
        long bytes = 0;
        try {
            for (int i = 1; ; i++) {
                Path p = blob.resolveSibling(blob.getFileName() + "." + String.format("%04d", i));
                if (!Files.isRegularFile(p)) break;
                out.add(p); bytes += Files.size(p);
            }
        } catch (IOException e) { return new ArrayList<>(); }
        return bytes == 0 ? new ArrayList<>() : out;
    }

    static InputStream joined(List<Path> pieces) throws IOException {
        List<InputStream> ins = new ArrayList<>();
        for (Path p : pieces) ins.add(Files.newInputStream(p));
        return new SequenceInputStream(Collections.enumeration(ins));
    }

    static int readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int n = 0;
        while (n < len) { int k = in.read(b, off + n, len - n); if (k < 0) break; n += k; }
        return n;
    }

    /** One sealed file, opened as its entry's line says and checked whole (eusafe's Blob.read). What reached the output before a failure is not the file. */
    static void openBlob(Map<String, Object> r, InputStream in, OutputStream out) throws Exception {
        String id = str(r, "id");
        byte[] key;
        try { key = Base64.getDecoder().decode(str(r, "key")); } catch (IllegalArgumentException ex) { key = new byte[0]; }
        long size = r.get("size") instanceof Number ? num(r, "size") : -1;
        if (key.length != 32 || size < 0 || (r.get("v") instanceof Number && num(r, "v") > 1)) throw new BadBlob("it was attached by a newer eusafe in a way this program does not read");
        byte[] idb = new byte[16];
        for (int i = 0; i < 16; i++) idb[i] = (byte) Integer.parseInt(id.substring(i * 2, i * 2 + 2), 16);
        byte[] head = new byte[24];
        if (readFully(in, head, 0, 24) < 24 || head[0] != 'E' || head[1] != 'U' || head[2] != 'F' || head[3] != '1') throw new BadBlob("it is not a sealed file of eusafe's, or is cut off at its start");
        if (!Arrays.equals(Arrays.copyOfRange(head, 4, 20), idb)) throw new BadBlob("it is another file's sealed copy under this one's name");
        int chunk = java.nio.ByteBuffer.wrap(head, 20, 4).getInt();
        if (chunk < 1 || chunk > 1024 * 1024) throw new BadBlob("it is damaged at its start");
        SecretKeySpec spec = new SecretKeySpec(key, "AES");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        int piece = 12 + chunk + 16;
        byte[] buf = new byte[piece];
        long index = 0, left = size;
        int ahead = in.read();
        while (true) {
            int n = 0;
            if (ahead >= 0) { buf[0] = (byte) ahead; n = 1; }
            n += readFully(in, buf, n, piece - n);
            ahead = n == piece ? in.read() : -1;
            boolean last = ahead < 0;
            if (n < 28) throw new BadBlob("it is cut off");
            byte[] plain;
            try {
                c.init(Cipher.DECRYPT_MODE, spec, new GCMParameterSpec(128, buf, 0, 12));
                c.updateAAD(java.nio.ByteBuffer.allocate(33).put(head, 0, 4).put(idb).putInt(chunk).putLong(index).put((byte) (last ? 1 : 0)).array());
                plain = c.doFinal(buf, 12, n - 12);
            } catch (java.security.GeneralSecurityException ex) { throw new BadBlob("it is damaged or cut off (its piece " + (index + 1) + " does not check)"); }
            int take = (int) Math.min(left, plain.length);
            if (take > 0) { sha.update(plain, 0, take); out.write(plain, 0, take); left -= take; }
            index++;
            if (last) break;
        }
        if (left > 0 || !hex(sha.digest()).equalsIgnoreCase(str(r, "sha256"))) throw new BadBlob("it opens but is not the file the entry names (its length or its check sum differs)");
    }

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
        printPasskeys(out, h);
        printFiles(out, h, str(cur, "title"));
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

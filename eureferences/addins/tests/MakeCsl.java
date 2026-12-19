// For the add-ons' tests (rules.test.mjs): what the JVM's rules make of a made-up BibTeX library, read from standard
// input: the library written as CSL-JSON (the file both sides then check against) and the eight-letter address the
// rules give each work that has none (ZoteroAddress.made, a SHA-256 the add-ons work out in JavaScript), one a line.
// Run by java's source launcher with eureferences-core's jar on the class path; writes nothing anywhere.
import com.eumeter.eureferences.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class MakeCsl {
    public static void main(String[] args) throws Exception {
        String bib = new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
        List<Work> works = BibTex.INSTANCE.parse(bib);
        StringBuilder made = new StringBuilder();
        for (Work w : works) made.append(ZoteroAddress.INSTANCE.made$eureferences_core(w)).append('\n');
        System.out.print(CslJson.INSTANCE.write(works) + "\u0000" + made);
    }
}

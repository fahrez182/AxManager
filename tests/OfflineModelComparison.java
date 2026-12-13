import frb.axeron.manager.ai.OfflineInference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Small exact-answer check; not a general measure of model quality. */
public final class OfflineModelComparison {
    private record Item(String id, String question, String expected) {}
    private static final List<Item> ITEMS = List.of(
        new Item("arithmetic", "If a notebook costs 17 units, how much do 6 notebooks cost after a total discount of 13 units? Answer with just the number.", "89"),
        new Item("calendar", "If today is Tuesday, what day of the week will it be in 38 days? Answer with just the day.", "Friday"),
        new Item("trace", "Python: s=0; for i in range(1,6), add i*2 to s if i is even and subtract i from s otherwise. What is s? Answer with just the number.", "3"),
        new Item("sorting", "Sort these from smallest to largest: -2, 3, -10, 0. Output only the numbers separated by commas.", "-10,-2,0,3"),
        new Item("logic", "Nora arrived before Omid. Sara arrived after Omid but before Reza. Who arrived third? Answer with just the name.", "Sara"),
        new Item("persian", "علی ۱۲ کتاب دارد و ۵ کتاب به سارا می‌دهد. چند کتاب برای علی می‌ماند؟ پاسخ را فقط با رقم انگلیسی بنویس.", "7")
    );

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Supply model paths in order: Qwen2.5 0.5B, Qwen2.5 1.5B, Qwen3 4B");
        String[] labels = {"Qwen2.5-0.5B", "Qwen2.5-1.5B", "Qwen3-4B"};
        for (int i = 0; i < args.length; i++) {
            byte[] path = Path.of(args[i]).toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8);
            int passes = 0;
            for (Item item : ITEMS) {
                String prompt = item.question + (i == 2 ? "\n/no_think" : "");
                long start = System.nanoTime();
                String reply = new String(OfflineInference.generate(path, prompt.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                double elapsed = (System.nanoTime() - start) / 1e9;
                String clean = reply.replaceFirst("(?s)^\\s*<think>\\s*</think>", "")
                    .replaceAll("\\s+", "").replaceFirst("\\.$", "");
                boolean correct = clean.equalsIgnoreCase(item.expected);
                if (correct) passes++;
                System.out.printf(Locale.ROOT, "%s %s %s %.2fs response=%s%n",
                    labels[i], item.id, correct ? "PASS" : "MISS", elapsed, reply.strip().replace("\n", " "));
            }
            System.out.printf(Locale.ROOT, "%s: %d/%d%n", labels[i], passes, ITEMS.size());
        }
    }
}

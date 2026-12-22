package app.seatrush.guide;

import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import static app.seatrush.guide.GuideCatalogue.*;
import static app.seatrush.guide.LocalEncoder.cosine;

@Service
class GuideService {
    record Pick(Show show, List<Integer> units, List<String> labels, int quantity,
                int totalPaise, int available, String reason) {}
    record Answer(String message, List<String> filters, List<Pick> picks,
                  boolean personalized, boolean semantic, boolean bookings) {}
    private record Match(Pick pick, double score, float[] vector) {}

    private final GuideCatalogue catalogue;
    private final LocalEncoder encoder;
    GuideService(GuideCatalogue catalogue, LocalEncoder encoder) {
        this.catalogue = catalogue;
        this.encoder = encoder;
    }

    Answer ask(String city, List<String> turns, String email) {
        String last = turns.isEmpty() ? "" : GuideQuery.normalize(turns.getLast());
        String help = help(last);
        if (help != null && !mixed(last)) return new Answer(help, List.of(), List.of(), false, false, true);
        var answer = suggest(city, turns, catalogue.load(email));
        if (help == null) return answer;
        return new Answer(help + " " + answer.message, answer.filters, answer.picks, answer.personalized, answer.semantic, false);
    }

    private boolean mixed(String text) {
        return text.matches(".*\\b(tonight|today|tomorrow|weekend|shows?|movies?|events?|comedy|concerts?|matches|sports|find|search|under|after|before|theatre|workshops?)\\b.*");
    }

    private String help(String text) {
        if (text.matches(".*\\b(cancel|cancellation|refunds?|refunded)\\b.*"))
            return "Open My bookings to cancel at least two hours before showtime if all tickets are unused. The full test amount goes back to the original payment method. Check refund status there.";
        if (text.matches(".*\\b(qr|my tickets|my bookings|download|ticket email)\\b.*"))
            return "Open My bookings and select View tickets. Download one QR ticket per guest. Your confirmation email is available below the code.";
        if (text.matches(".*\\b(payment failed|payment status|failed payment|charged twice|money deducted)\\b.*"))
            return "Check payment status in My bookings before retrying. You can resume while the hold is active. A payment received after expiry is queued for a refund.";
        if (text.matches(".*\\b(how long|hold time|how to book|how do i book|how to pay)\\b.*"))
            return "Review the suggested tickets and sign in to hold them for up to five minutes. Only checkout confirms a booking. I can suggest tickets, but I cannot pay or place holds for you.";
        return null;
    }

    Answer suggest(String city, List<String> turns, Stock stock) {
        GuideQuery q = new GuideQuery(city);
        for (String turn : turns) if (help(GuideQuery.normalize(turn)) == null || mixed(GuideQuery.normalize(turn))) q.apply(turn, stock);
        if (q.quantity < 1 || q.quantity > 6)
            return empty(q, "Choose between one and six tickets per booking.");
        if (LocalDate.MIN.equals(q.first))
            return empty(q, "That date is invalid. Try a day of the week or a date like 2027-01-15.");

        Map<String, Show> events = new LinkedHashMap<>();
        stock.shows().forEach(s -> events.putIfAbsent(s.slug(), s));
        var interests = events.values().stream().filter(s -> stock.interests().contains(s.slug())).toList();
        boolean discover = turns.isEmpty() || q.query.matches("(recommend(ations| me something)?|for me|surprise me|my picks)");
        boolean personal = !interests.isEmpty() && q.similar == null && q.title == null;
        var reference = events.get(q.similar);
        float[] search = reference == null ? encoder.encode(q.query) : encoder.document(reference.document());
        var matches = new ArrayList<Match>();
        for (var event : events.values()) {
            if (discover && !interests.isEmpty() && stock.interests().contains(event.slug())) continue;
            var slots = stock.shows().stream().filter(s -> s.slug().equals(event.slug()) && q.matches(s)).toList();
            if (slots.isEmpty()) continue;
            float[] vector = encoder.document(event.document());
            double semantic = cosine(search, vector);
            if (reference != null && reference.category().equals(event.category())) semantic += .35;
            double literal = lexical(q.query, event);
            Show nearest = null;
            double taste = 0;
            if (personal) {
                for (var liked : interests) {
                    double affinity = cosine(vector, encoder.document(liked.document()));
                    if (liked.category().equals(event.category())) affinity += 0.25;
                    if (affinity > taste) { taste = affinity; nearest = liked; }
                }
            }
            boolean constrained = q.filters().size() > 2 || q.title != null || q.similar != null || q.quantity > 1;
            if (!constrained && !q.query.isEmpty() && !generic(q.query) && semantic < .20 && literal == 0) continue;
            double score = semantic + literal + taste * (discover ? 1 : .12);
            String reason = event.genre() + " · " + event.category();
            if (reference != null) reason = "Similar to " + reference.title();
            else if (nearest != null && discover) reason = "Because you chose " + nearest.title();
            for (var show : slots) {
                var available = stock.seats().getOrDefault(show.id(), List.of());
                var pick = seats(q, show, available, reason);
                if (pick != null) matches.add(new Match(pick, score, vector));
            }
        }
        if (matches.isEmpty()) return empty(q, discover
            ? "No new picks in this city right now. Try a different city or search all events."
            : "No matching tickets found. Try another day, a higher budget or a smaller group.");
        Comparator<Match> ranking = Comparator.comparingDouble(Match::score).reversed();
        if (q.cheap) ranking = Comparator.<Match>comparingInt(m -> m.pick.totalPaise).thenComparing(ranking);
        matches.sort(ranking.thenComparing(m -> m.pick.show.startsAt()).thenComparing(m -> m.pick.show.id()));
        if (!discover && !q.cheap && q.category == null && q.title == null) {
            // Avoid filling the answer with irrelevant alternatives to a strong match.
            double cutoff = matches.getFirst().score() - .21;
            matches.removeIf(m -> m.score() < cutoff);
        }
        var selected = new ArrayList<Match>();
        while (selected.size() < 3 && !matches.isEmpty()) {
            // Diversify the cold-start rail instead of showing three near-identical events.
            var best = discover && !personal ? diverse(matches, selected) : matches.getFirst();
            selected.add(best);
            matches.removeIf(m -> m.pick.show.slug().equals(best.pick.show.slug()));
        }
        var picks = selected.stream().map(Match::pick).toList();
        String message = discover ? (personal ? "Based on your saved events and bookings." : "A mix of upcoming events.")
            : "I found " + picks.size() + (picks.size() == 1 ? " option" : " options") +
                " in " + q.city + ". Prices are for the whole group before offers. Review to hold tickets.";
        return new Answer(message, q.filters(), picks, personal, selected.getFirst().vector.length > 0, false);
    }

    private static Match diverse(List<Match> candidates, List<Match> selected) {
        if (selected.isEmpty()) return candidates.getFirst();
        return candidates.stream().min(Comparator.comparingDouble(c -> selected.stream()
            .mapToDouble(p -> cosine(c.vector, p.vector)
                + (c.pick.show.category().equals(p.pick.show.category()) ? .50 : 0)).max().orElse(0))).orElseThrow();
    }

    private static Answer empty(GuideQuery q, String message) {
        return new Answer(message, q.filters(), List.of(), false, false, false);
    }

    private static boolean generic(String text) {
        return text.matches(".*\\b(recommend|recommendations|suggest|suggestions|events|anything|something|popular|shows|tickets|book|plans)\\b.*");
    }

    private static double lexical(String query, Show event) {
        if (query.isBlank()) return 0;
        var document = GuideQuery.normalize(event.document());
        if (GuideQuery.normalize(event.title()).contains(query)) return 1;
        return Arrays.stream(query.split("[^\\p{L}0-9]+")).filter(w -> w.length() > 3)
            .distinct().filter(w -> document.contains(w)).limit(4).count() * .12;
    }

    private static final java.util.regex.Pattern LABEL = java.util.regex.Pattern.compile("^(.*?)(\\d+)$");

    private static boolean contiguous(List<Unit> block) {
        if (block.size() == 1) return true;
        String row = null;
        int previous = -1;
        for (var u : block) {
            var m = LABEL.matcher(u.label());
            if (!m.matches() || m.group(2).length() > 6) return false;
            int column = Integer.parseInt(m.group(2));
            if (row != null && (!row.equals(m.group(1)) || column != previous + 1 || u.aisleBefore())) return false;
            row = m.group(1);
            previous = column;
        }
        return true;
    }

    static Pick seats(GuideQuery q, Show show, List<Unit> available, String reason) {
        int count = q.quantity;
        if (available.size() < count) return null;
        boolean general = show.admission().equals("GENERAL");
        Pick best = null;
        int distance = Integer.MAX_VALUE;
        for (int start = 0; start <= available.size() - count; start++) {
            var block = available.subList(start, start + count);
            if (!general && !contiguous(block)) continue;
            int total = block.stream().mapToInt(Unit::price).sum();
            if (q.total ? !q.fits(total) : block.stream().anyMatch(u -> !q.fits(u.price()))) continue;
            int offset = general ? 0 : Math.abs(block.getFirst().centerOffset() + block.getLast().centerOffset());
            if (best == null || total < best.totalPaise || (total == best.totalPaise && offset < distance)) {
                best = new Pick(show, general ? List.of() : block.stream().map(Unit::unit).toList(),
                    general ? List.of() : block.stream().map(Unit::label).toList(), count, total, available.size(), reason);
                distance = offset;
            }
            if (general) break;
        }
        return best;
    }
}

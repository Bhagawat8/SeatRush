package app.seatrush.guide;

import java.time.*;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.Pattern;
import static app.seatrush.guide.GuideCatalogue.*;

// Extract hard constraints before semantic ranking. Later turns replace individual filters.
final class GuideQuery {
    private static final Pattern BUDGET = Pattern.compile(
        "(?:(under|below|less than|up to|upto|within|max(?:imum)?|budget(?: of)?|at most)\\s*(?:₹|rs\\.?|inr)?|(?:₹|rs\\.?|inr))\\s*(\\d{1,7})(?!\\d)");
    private static final Pattern PARTY = Pattern.compile(
        "\\b(?:for|group of|party of|we are)\\s+(\\d{1,3})\\b(?!\\s*(?:pm|am|rs|rupees))|\\b(\\d{1,3})\\s+(?:tickets?|people|seats?|guests?|friends|adults|of us)\\b");
    private static final Pattern TOPIC = Pattern.compile(
        "\\b(football|soccer|basketball|cricket|tennis|badminton|hockey|kabaddi|baseball|jazz|rock|classical|hip hop|ballet|yoga)\\b");
    private static final Pattern CLOCK = Pattern.compile(
        "\\b(after|before|at|from)?\\s*(1[0-2]|[1-9])(?::([0-5]\\d))?\\s*(am|pm)\\b");
    private static final List<String> NUMBERS = List.of("zero","one","two","three","four","five","six","seven","eight","nine","ten");
    private static final Map<String, String> CATEGORIES = Map.of(
        "Movies", "movies?|films?|cinema|screenings?", "Concerts", "concerts?|gigs?|live music|music festivals?",
        "Sports", "sports?|cricket|matches|match|t20", "Comedy", "comedy|funny|stand[ -]?up",
        "Workshops", "workshops?|pottery|ceramics?", "Theatre", "plays?|theatre|theater|dramas?");
    String city;
    String category, language, format, venue, title, similar, topic;
    String query = "";
    int quantity = 1;
    Integer rupees;
    boolean strict, total, cheap, family;
    LocalDate first, last;
    int from = 0, until = 1440;
    String period;

    GuideQuery(String city) { this.city = city; }

    static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("(?<=\\d),(?=\\d)", "").replaceAll("\\s+", " ").strip();
    }

    void apply(String input, Stock stock) {
        String text = normalize(input);
        if (text.isBlank()) return;
        for (int i = 0; i < NUMBERS.size(); i++) text = text.replaceAll("\\b" + NUMBERS.get(i) + "\\b", String.valueOf(i));
        text = text.replaceAll("\\b(\\d{1,4})k\\b", "$1000");
        if (text.matches(".*\\b(any date|any day|all dates)\\b.*")) first = last = null;
        if (text.matches(".*\\b(any time|anytime|all times)\\b.*")) setTime(0, 1440, null);
        if (text.matches(".*\\b(any price|any budget|no budget|no limit|remove budget)\\b.*")) rupees = null;
        if (text.contains("any language")) language = null;
        if (text.contains("any venue")) venue = null;
        if (text.contains("any format")) format = null;
        if (text.contains("all events") || text.contains("anything else")) {
            title = similar = category = topic = null;
            query = "";
        }

        boolean foundTitle = false;
        for (var show : stock.shows()) {
            if (text.contains(normalize(show.title()))) {
                if (text.contains("like ") || text.contains("similar to ")) {
                    similar = show.slug();
                    title = null;
                } else {
                    title = show.slug();
                    similar = null;
                }
                foundTitle = true;
                category = topic = null;
                query = "";
                text = text.replace(normalize(show.title()), " ");
                break;
            }
        }
        for (var show : stock.shows()) {
            String cityName = normalize(show.city());
            if (!cityName.isEmpty() && Pattern.compile("\\b" + Pattern.quote(cityName) + "\\b").matcher(text).find()) {
                if (!city.equalsIgnoreCase(show.city())) venue = null;
                city = show.city();
            }
            if (text.contains(normalize(show.venue()))) venue = show.venue();
        }
        boolean subject = false;
        if (!foundTitle) {
            for (var entry : CATEGORIES.entrySet()) {
                if (Pattern.compile("\\b(?:" + entry.getValue() + ")\\b").matcher(text).find()) {
                    category = entry.getKey();
                    title = similar = topic = null;
                    subject = true;
                    break;
                }
            }
        }
        var specific = TOPIC.matcher(text);
        if (specific.find()) topic = specific.group(1);
        for (String lang : List.of("English", "Hindi", "Marathi", "Tamil", "Telugu", "Kannada", "Bengali", "Malayalam")) {
            if (text.contains(normalize(lang))) language = lang;
        }
        if (text.contains("imax")) format = "IMAX";
        else if (text.contains("3d")) format = "3D";
        else if (text.contains("2d")) format = "2D";
        if (text.matches(".*\\b(cheap|cheaper|cheapest|affordable|lowest price|budget friendly)\\b.*")) cheap = true;
        if (text.matches(".*\\b(family|kids|children|all ages)\\b.*")) family = true;
        var party = PARTY.matcher(text);
        if (party.find()) quantity = Integer.parseInt(party.group(1) != null ? party.group(1) : party.group(2));
        else if (text.contains("couple") || text.contains("pair of seats")) quantity = 2;
        var budget = BUDGET.matcher(text);
        if (budget.find()) {
            rupees = Integer.valueOf(budget.group(2));
            strict = Set.of("under", "below", "less than").contains(Objects.toString(budget.group(1), ""));
            total |= text.matches(".*\\b(total|altogether|combined|in all|overall)\\b.*");
        }
        if (text.contains("per person") || text.contains("per ticket") || text.contains("each")) total = false;
        if (text.contains("total budget") || text.contains("in total")) total = true;
        dates(text, stock.today());
        hours(text);
        if (!foundTitle && (subject || query.isEmpty() || !isRefinement(text))) query = normalize(input);
    }

    private boolean isRefinement(String text) {
        return text.matches(".*\\b(instead|cheaper|cheapest|only|under|within|below|before|after|for|tickets?|seats?|any|no|morning|tomorrow|today|evening|afternoon|weekend|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|pune|mumbai|bengaluru|bangalore|delhi|english|hindi|marathi|tamil|telugu|kannada|bengali|malayalam|imax|2d|3d|rupees|total)\\b.*")
            || text.contains("₹");
    }

    private void dates(String text, LocalDate today) {
        if (text.matches(".*\\b(today|tonight)\\b.*")) first = last = today;
        if (text.contains("tomorrow")) first = last = today.plusDays(text.contains("day after tomorrow") ? 2 : 1);
        if (text.contains("weekend")) {
            first = today.getDayOfWeek() == DayOfWeek.SUNDAY ? today.minusDays(1)
                : today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
            if (text.contains("next weekend")) first = first.plusWeeks(1);
            last = first.plusDays(1);
        }
        for (DayOfWeek d : DayOfWeek.values()) {
            if (text.contains(d.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT))) {
                String weekday = d.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT);
                first = last = text.contains("next " + weekday)
                    ? today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(d.getValue() - 1L)
                    : today.with(TemporalAdjusters.nextOrSame(d));
            }
        }
        var day = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b").matcher(text);
        if (day.find()) {
            try { first = last = LocalDate.parse(day.group()); }
            catch (DateTimeException invalid) { first = last = LocalDate.MIN; }
        }
    }

    private void hours(String text) {
        if (text.contains("morning")) setTime(0, 720, "Morning");
        if (text.contains("afternoon")) setTime(720, 1020, "Afternoon");
        if (text.contains("evening")) setTime(1020, 1260, "Evening");
        if (text.contains("tonight") || text.contains("at night") || text.contains("late night")) setTime(1080, 1440, "Night");
        var clock = CLOCK.matcher(text);
        if (clock.find()) {
            int minutes = (Integer.parseInt(clock.group(2)) % 12 + ("pm".equals(clock.group(4)) ? 12 : 0)) * 60
                + Integer.parseInt(Objects.toString(clock.group(3), "0"));
            String raw = clock.group().strip();
            String label = Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
            switch (Objects.toString(clock.group(1), "at")) {
                case "after" -> setTime(minutes + 1, 1440, label);
                case "from" -> setTime(minutes, 1440, label);
                case "before" -> setTime(0, minutes, label);
                default -> setTime(minutes, minutes + 1, label);
            }
        }
    }

    private void setTime(int start, int end, String label) { from = start; until = end; period = label; }

    private boolean topicMatches(Show show) {
        if (topic == null) return true;
        var text = normalize(show.document()).replace('-', ' ');
        return switch (topic) {
            case "soccer", "football" -> text.contains("soccer") || text.contains("football");
            case "cricket" -> text.contains("cricket") || text.contains("t20");
            default -> Pattern.compile("\\b" + Pattern.quote(topic) + "\\b").matcher(text).find();
        };
    }

    boolean matches(Show show) {
        var local = show.startsAt().atZoneSameInstant(INDIA);
        int minutes = local.getHour() * 60 + local.getMinute();
        return city.equalsIgnoreCase(show.city()) && topicMatches(show) && (category == null || category.equals(show.category()))
            && (title == null || title.equals(show.slug())) && !show.slug().equals(similar)
            && (venue == null || venue.equals(show.venue()))
            && (format == null || show.presentation().toUpperCase(Locale.ROOT).contains(format))
            && (language == null || normalize(show.language()).contains(normalize(language)))
            && (!family || "All ages".equalsIgnoreCase(show.audience()))
            && (first == null || (!local.toLocalDate().isBefore(first) && !local.toLocalDate().isAfter(last)))
            && minutes >= from && minutes < until;
    }

    boolean fits(int paise) {
        if (rupees == null) return true;
        long limit = rupees * 100L;
        return strict ? paise < limit : paise <= limit;
    }

    List<String> filters() {
        var filters = new ArrayList<String>();
        filters.add(city);
        for (var item : new String[]{category, topic, venue, language, format, period}) if (item != null) filters.add(item);
        if (family) filters.add("All ages");
        if (first != null && !first.equals(LocalDate.MIN)) filters.add(first.equals(last) ? first.toString() : "Weekend · " + first);
        if (rupees != null) filters.add((strict ? "Under ₹" : "Up to ₹") + rupees + (total ? " total" : " each"));
        if (cheap) filters.add("Lowest price");
        filters.add(quantity + (quantity == 1 ? " ticket" : " tickets"));
        return filters;
    }
}

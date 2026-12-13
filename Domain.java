import java.io.Serializable;
import java.util.*;

/** ABSTRACTION: every stored object has an ID and timestamp; subclasses supply the ID prefix. */
abstract class BaseEntity implements Serializable {
    private final String id = prefix() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    private final long createdAt = System.currentTimeMillis();
    protected abstract String prefix();
    public String getId() { return id; }
    public long getCreatedAt() { return createdAt; }
}

enum Status { PENDING, IN_PROGRESS, RESOLVED }
enum Priority { LOW, MEDIUM, HIGH }

/** POLYMORPHISM: each category overrides its own resolution deadline (SLA). */
enum Category {
    CLASSROOM("Classroom") { int slaHours() { return 72; } },
    HOSTEL("Hostel") { int slaHours() { return 48; } },
    CLEANLINESS("Cleanliness") { int slaHours() { return 48; } },
    DRINKING_WATER("Drinking Water") { int slaHours() { return 24; } },
    CANTEEN("Canteen") { int slaHours() { return 72; } },
    INTERNET("Internet") { int slaHours() { return 48; } },
    OTHER("Other") { int slaHours() { return 96; } };
    final String label;
    Category(String l) { label = l; }
    abstract int slaHours();
}

/** Strategy interface: swap in a smarter rule (e.g. ML) without touching the service. */
interface PriorityRule { Priority assess(String text, Category c); }

class KeywordPriorityRule implements PriorityRule {
    private static final List<String> HIGH = List.of("fire", "leak", "short circuit", "sparks", "unsafe", "harass",
            "ragging", "snake", "no water", "food poison", "sick", "danger", "broken glass");
    private static final List<String> LOW = List.of("suggest", "would be nice", "improve");
    public Priority assess(String text, Category c) {
        String s = text.toLowerCase();
        for (String k : HIGH) if (s.contains(k)) return Priority.HIGH;
        if (c == Category.DRINKING_WATER) return Priority.MEDIUM;
        for (String k : LOW) if (s.contains(k)) return Priority.LOW;
        return Priority.MEDIUM;
    }
}

/** ENCAPSULATION: all state is private; changes go through validated methods. INHERITANCE: extends BaseEntity. */
class Complaint extends BaseEntity {
    private final Category category;
    private final String description;
    private final Priority priority;
    private Status status = Status.PENDING;
    private int upvotes;
    private final List<String[]> timeline = new ArrayList<>(); // {time, status, note}

    Complaint(Category c, String d, Priority p) {
        category = c; description = d; priority = p;
        timeline.add(new String[]{"" + getCreatedAt(), status.name(), "Complaint received"});
    }
    protected String prefix() { return "CMP"; }
    Category getCategory() { return category; }
    Priority getPriority() { return priority; }
    Status getStatus() { return status; }
    int getUpvotes() { return upvotes; }
    synchronized void upvote() { upvotes++; }
    synchronized void update(Status s, String note) {
        status = s;
        timeline.add(new String[]{"" + System.currentTimeMillis(), s.name(), note == null ? "" : note.trim()});
    }
    boolean overdue() {
        return status != Status.RESOLVED && System.currentTimeMillis() > getCreatedAt() + category.slaHours() * 3600000L;
    }
    static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\"";
    }
    synchronized String json() {
        StringBuilder b = new StringBuilder("{\"id\":").append(q(getId()))
            .append(",\"categoryKey\":").append(q(category.name())).append(",\"category\":").append(q(category.label))
            .append(",\"description\":").append(q(description)).append(",\"priority\":").append(q(priority.name()))
            .append(",\"status\":").append(q(status.name())).append(",\"upvotes\":").append(upvotes)
            .append(",\"createdAt\":").append(getCreatedAt()).append(",\"slaHours\":").append(category.slaHours())
            .append(",\"overdue\":").append(overdue()).append(",\"timeline\":[");
        for (int i = 0; i < timeline.size(); i++) {
            String[] t = timeline.get(i);
            b.append(i > 0 ? "," : "").append("{\"t\":").append(t[0]).append(",\"status\":").append(q(t[1]))
             .append(",\"note\":").append(q(t[2])).append("}");
        }
        return b.append("]}").toString();
    }
}

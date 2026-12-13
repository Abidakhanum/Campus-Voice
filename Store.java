import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

interface ComplaintRepository {
    void save(Complaint c);
    Optional<Complaint> find(String id);
    List<Complaint> all();
}

/** Persists complaints to disk so data survives restarts. */
class FileRepository implements ComplaintRepository {
    private final Map<String, Complaint> map = new ConcurrentHashMap<>();
    private final Path file;
    @SuppressWarnings("unchecked")
    FileRepository(Path f) {
        file = f;
        if (Files.exists(f)) try (var in = new ObjectInputStream(Files.newInputStream(f))) {
            map.putAll((Map<String, Complaint>) in.readObject());
        } catch (Exception e) { System.err.println("Load failed: " + e); }
    }
    public synchronized void save(Complaint c) {
        map.put(c.getId(), c);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var out = new ObjectOutputStream(Files.newOutputStream(file))) { out.writeObject(new HashMap<>(map)); }
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    public Optional<Complaint> find(String id) { return Optional.ofNullable(map.get(id)); }
    public List<Complaint> all() { return new ArrayList<>(map.values()); }
}

class ComplaintService {
    private final ComplaintRepository repo;
    private final PriorityRule rule = new KeywordPriorityRule();
    ComplaintService(ComplaintRepository r) { repo = r; }

    Complaint submit(String cat, String desc) {
        desc = desc == null ? "" : desc.trim();
        if (desc.length() < 15 || desc.length() > 1000) throw new IllegalArgumentException("Description must be 15-1000 characters");
        Category c;
        try { c = Category.valueOf(cat); } catch (Exception e) { throw new IllegalArgumentException("Invalid category"); }
        Complaint x = new Complaint(c, desc, rule.assess(desc, c));
        repo.save(x);
        return x;
    }
    Complaint get(String id) {
        return repo.find(id == null ? "" : id.trim().toUpperCase()).orElseThrow(() -> new IllegalArgumentException("Complaint not found"));
    }
    Complaint upvote(String id) { Complaint c = get(id); c.upvote(); repo.save(c); return c; }
    Complaint update(String id, String st, String note) {
        Complaint c = get(id);
        try { c.update(Status.valueOf(st), note); } catch (Exception e) { throw new IllegalArgumentException("Invalid status"); }
        repo.save(c);
        return c;
    }
    List<Complaint> list(String status, String cat) {
        return repo.all().stream()
            .filter(c -> status == null || status.isEmpty() || c.getStatus().name().equals(status))
            .filter(c -> cat == null || cat.isEmpty() || c.getCategory().name().equals(cat))
            .sorted(Comparator.comparing((Complaint c) -> c.getPriority().ordinal()).reversed()
                .thenComparing(Comparator.comparingInt(Complaint::getUpvotes).reversed())
                .thenComparingLong(Complaint::getCreatedAt))
            .collect(Collectors.toList());
    }
    String stats() {
        List<Complaint> all = repo.all();
        StringBuilder cat = new StringBuilder();
        for (Category c : Category.values()) {
            long n = all.stream().filter(x -> x.getCategory() == c).count();
            cat.append(cat.length() > 0 ? "," : "").append(Complaint.q(c.label)).append(":").append(n);
        }
        return "{\"total\":" + all.size() + ",\"pending\":" + cnt(all, Status.PENDING) + ",\"inProgress\":" + cnt(all, Status.IN_PROGRESS)
            + ",\"resolved\":" + cnt(all, Status.RESOLVED) + ",\"overdue\":" + all.stream().filter(Complaint::overdue).count()
            + ",\"high\":" + all.stream().filter(x -> x.getPriority() == Priority.HIGH && x.getStatus() != Status.RESOLVED).count()
            + ",\"byCategory\":{" + cat + "}}";
    }
    private long cnt(List<Complaint> l, Status s) { return l.stream().filter(c -> c.getStatus() == s).count(); }
}

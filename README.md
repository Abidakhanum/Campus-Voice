# Campus Voice – Anonymous Campus Complaint Management System
Pure Java 17+ (no dependencies). Run:
    javac -d out *.java && java -cp out Main      # then open http://localhost:8080
    ADMIN_PASSWORD=yourpass java -cp out Main     # set a real admin password
OOP map: Abstraction (BaseEntity, ComplaintRepository, PriorityRule) · Encapsulation (Complaint private state) ·
Inheritance (Complaint extends BaseEntity) · Polymorphism (Category.slaHours(), PriorityRule/Repository implementations).
Extras: auto-priority, SLA/overdue flags, status timeline with admin remarks, community "me too" votes, analytics dashboard,
rate limiting, token-based admin sessions, disk persistence (data/complaints.ser), no IP/identity stored.

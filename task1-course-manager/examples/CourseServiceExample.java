package examples;

import java.math.BigDecimal;
import java.util.List;

/**
 * Иллюстративный скелет новой архитектуры (не компилируемый проект).
 * Показывает разделение ответственности и применение паттернов.
 */
public class CourseServiceExample {

    // --- Domain ---

    public enum CourseType { ONLINE, OFFLINE }

    public interface Course {
        String getId();
        CourseType getType();
        GradingStrategy getGradingStrategy();
    }

    public record CourseSpec(String title, String description) {}

    public record Score(String lessonId, int points) {}

    public record Grade(BigDecimal value, String letter) {}

    public record Money(BigDecimal amount, String currency) {}

    public record PaymentResult(boolean success, String transactionId) {}

    // --- Factory Method ---

    public interface CourseFactory {
        Course createCourse(CourseSpec spec);
    }

    public static class OnlineCourseFactory implements CourseFactory {
        private final GradingStrategy defaultGrading;

        public OnlineCourseFactory(GradingStrategy defaultGrading) {
            this.defaultGrading = defaultGrading;
        }

        @Override
        public Course createCourse(CourseSpec spec) {
            return new OnlineCourse(spec.title(), defaultGrading);
        }
    }

    public static class OfflineCourseFactory implements CourseFactory {
        private final GradingStrategy defaultGrading;

        public OfflineCourseFactory(GradingStrategy defaultGrading) {
            this.defaultGrading = defaultGrading;
        }

        @Override
        public Course createCourse(CourseSpec spec) {
            return new OfflineCourse(spec.title(), defaultGrading);
        }
    }

    public static class OnlineCourse implements Course {
        private final String title;
        private final GradingStrategy gradingStrategy;

        public OnlineCourse(String title, GradingStrategy gradingStrategy) {
            this.title = title;
            this.gradingStrategy = gradingStrategy;
        }

        @Override
        public String getId() { return "online-" + title.hashCode(); }

        @Override
        public CourseType getType() { return CourseType.ONLINE; }

        @Override
        public GradingStrategy getGradingStrategy() { return gradingStrategy; }
    }

    public static class OfflineCourse implements Course {
        private final String title;
        private final GradingStrategy gradingStrategy;

        public OfflineCourse(String title, GradingStrategy gradingStrategy) {
            this.title = title;
            this.gradingStrategy = gradingStrategy;
        }

        @Override
        public String getId() { return "offline-" + title.hashCode(); }

        @Override
        public CourseType getType() { return CourseType.OFFLINE; }

        @Override
        public GradingStrategy getGradingStrategy() { return gradingStrategy; }
    }

    // --- Strategy ---

    public interface GradingStrategy {
        Grade calculateGrade(List<Score> scores);
    }

    public static class AverageGradingStrategy implements GradingStrategy {
        @Override
        public Grade calculateGrade(List<Score> scores) {
            double avg = scores.stream().mapToInt(Score::points).average().orElse(0);
            return new Grade(BigDecimal.valueOf(avg), mapLetter(avg));
        }

        private String mapLetter(double avg) {
            if (avg >= 90) return "A";
            if (avg >= 75) return "B";
            return "C";
        }
    }

    // --- Adapter ---

    public interface PaymentGateway {
        PaymentResult charge(Money amount, String userId);
    }

    /** Внешний SDK — не меняем, только оборачиваем. */
    public static class ExternalPaymentApi {
        public String processPayment(String userId, double amount) {
            return "txn-external-123";
        }
    }

    public static class StripePaymentAdapter implements PaymentGateway {
        private final ExternalPaymentApi api;

        public StripePaymentAdapter(ExternalPaymentApi api) {
            this.api = api;
        }

        @Override
        public PaymentResult charge(Money amount, String userId) {
            String txnId = api.processPayment(userId, amount.amount().doubleValue());
            return new PaymentResult(true, txnId);
        }
    }

    // --- Observer ---

    public interface DomainEvent {}

    public record CourseEnrolledEvent(String studentId, String courseId) implements DomainEvent {}

    public interface DomainEventListener {
        void onEvent(DomainEvent event);
    }

    public static class DomainEventPublisher {
        private final List<DomainEventListener> listeners;

        public DomainEventPublisher(List<DomainEventListener> listeners) {
            this.listeners = listeners;
        }

        public void publish(DomainEvent event) {
            listeners.forEach(l -> l.onEvent(event));
        }
    }

    public static class EmailNotifier implements DomainEventListener {
        @Override
        public void onEvent(DomainEvent event) {
            if (event instanceof CourseEnrolledEvent e) {
                sendEmail(e.studentId(), "Вы записаны на курс " + e.courseId());
            }
        }

        private void sendEmail(String to, String body) {
            // интеграция с почтовым сервисом
        }
    }

    // --- Repository ---

    public interface CourseRepository {
        Course findById(String id);
        void save(Course course);
    }

    // --- Facade / Application Service ---

    public static class EnrollmentService {
        private final CourseFactory courseFactory;
        private final PaymentGateway paymentGateway;
        private final CourseRepository courseRepository;
        private final DomainEventPublisher eventPublisher;

        public EnrollmentService(
                CourseFactory courseFactory,
                PaymentGateway paymentGateway,
                CourseRepository courseRepository,
                DomainEventPublisher eventPublisher) {
            this.courseFactory = courseFactory;
            this.paymentGateway = paymentGateway;
            this.courseRepository = courseRepository;
            this.eventPublisher = eventPublisher;
        }

        public void enroll(String studentId, CourseSpec spec, Money price) {
            Course course = courseFactory.createCourse(spec);
            courseRepository.save(course);

            PaymentResult payment = paymentGateway.charge(price, studentId);
            if (!payment.success()) {
                throw new IllegalStateException("Оплата не прошла");
            }

            eventPublisher.publish(new CourseEnrolledEvent(studentId, course.getId()));
        }

        public Grade finalizeGrade(Course course, List<Score> scores) {
            return course.getGradingStrategy().calculateGrade(scores);
        }
    }
}

# Задание 1. Рефакторинг системы управления онлайн-курсами

[← На главную](../README.md)

## 1. Краткий анализ исходной системы

Исходная система построена вокруг класса `CourseManager`, который совмещает несколько несвязанных обязанностей. Ниже — какие проблемы из условия в ней присутствуют и как они проявляются.

| Проблема из условия | Присутствует | Проявление в исходной системе |
|---------------------|:------------:|-------------------------------|
| Разнородные обязанности в одном классе (нарушение SRP) | Да | `CourseManager` создаёт курсы, хранит данные, считает оценки, шлёт уведомления и проводит оплату |
| Создание курсов через `if/else` и конструкторы | Да | `if (type == "online") new OnlineCourse(...)` — при новом типе меняется существующий код |
| Жёстко зафиксированный алгоритм оценки | Да | Один метод расчёта для всех курсов; смена алгоритма требует правки `CourseManager` |
| Уведомления встроены в бизнес-логику | Да | Вызовы `sendEmail(...)` прямо внутри методов сценариев |
| Прямая работа с платёжным API | Да | Конкретные классы внешнего SDK вызываются из бизнес-методов |
| Дублирование логики | Да | Похожие проверки и шаги повторяются в разных методах одного класса |

**Вывод анализа:** все шесть недостатков из условия присутствуют. Класс `CourseManager` является «божественным объектом» (God Object), нарушает принцип открытости/закрытости (OCP) и смешивает доменную логику с инфраструктурой.

### Условный вид исходного кода (антипаттерн)

```java
public class CourseManager {
    public Course createCourse(String type, String title) {
        if ("online".equals(type)) {
            return new OnlineCourse(title);
        } else if ("offline".equals(type)) {
            return new OfflineCourse(title);
        }
        throw new IllegalArgumentException(type);
    }

    public void enroll(String studentId, Course course) {
        // сохранение в коллекцию...
        externalPaymentApi.processPayment(studentId, course.getPrice());
        sendEmail(studentId, "Вы записаны на курс"); // уведомление внутри сценария
    }

    public Grade calculateFinalGrade(List<Integer> scores) {
        // один алгоритм для всех типов курсов
        int sum = scores.stream().mapToInt(i -> i).sum();
        return new Grade(sum / scores.size());
    }
}
```

---

## 2. Новая структура классов

### 2.1. Диаграмма классов

```mermaid
classDiagram
    direction TB

    class EnrollmentService {
        +enroll(studentId, courseId)
        +completeLesson(studentId, courseId, lessonId)
        +finalizeGrade(studentId, courseId)
    }

    class CourseFactory {
        <<interface>>
        +createCourse(spec) Course
    }

    class OnlineCourseFactory {
        +createCourse(spec) Course
    }

    class OfflineCourseFactory {
        +createCourse(spec) Course
    }

    class Course {
        <<interface>>
        +getId() String
        +getType() CourseType
    }

    class GradingStrategy {
        <<interface>>
        +calculateGrade(scores) Grade
    }

    class DomainEventPublisher {
        +publish(event)
    }

    class DomainEventListener {
        <<interface>>
        +onEvent(event)
    }

    class EmailNotifier {
        +onEvent(event)
    }

    class PaymentGateway {
        <<interface>>
        +charge(amount, userId) PaymentResult
    }

    class StripePaymentAdapter {
        +charge(amount, userId) PaymentResult
    }

    class ExternalPaymentApi {
        +processPayment(request)
    }

    class CourseRepository {
        <<interface>>
        +findById(id) Course
        +save(course)
    }

    EnrollmentService --> CourseFactory
    EnrollmentService --> GradingStrategy
    EnrollmentService --> PaymentGateway
    EnrollmentService --> CourseRepository
    EnrollmentService --> DomainEventPublisher

    OnlineCourseFactory ..|> CourseFactory
    OfflineCourseFactory ..|> CourseFactory
    EmailNotifier ..|> DomainEventListener
    DomainEventPublisher --> DomainEventListener
    StripePaymentAdapter ..|> PaymentGateway
    StripePaymentAdapter --> ExternalPaymentApi
```

### 2.2. Слои и ответственность классов

| Класс / интерфейс | Ответственность |
|-------------------|-----------------|
| `EnrollmentService` | Оркестрация сценариев: запись на курс, завершение урока, итоговая оценка. Не создаёт курсы через `if/else`, не вызывает внешний API и не шлёт email напрямую |
| `Course`, `OnlineCourse`, `OfflineCourse` | Доменные сущности курса |
| `CourseFactory`, `OnlineCourseFactory`, `OfflineCourseFactory` | Создание курсов нужного типа |
| `GradingStrategy`, `AverageGradingStrategy`, `WeightedGradingStrategy` | Алгоритмы расчёта итоговой оценки |
| `DomainEvent`, `CourseEnrolledEvent`, `PaymentCompletedEvent` | События домена |
| `DomainEventPublisher`, `DomainEventListener` | Публикация и подписка на события |
| `EmailNotifier`, `SmsNotifier` | Доставка уведомлений по каналам |
| `PaymentGateway`, `StripePaymentAdapter` | Абстракция и адаптация платёжной системы |
| `ExternalPaymentApi` | Сторонний SDK (не меняем) |
| `CourseRepository`, `UserRepository` | Доступ к хранилищу курсов и пользователей |

---

## 3. Паттерны проектирования

| Паттерн | Где используется | Какую задачу решает |
|---------|------------------|---------------------|
| **Factory Method** | `CourseFactory` и реализации `OnlineCourseFactory`, `OfflineCourseFactory` | Создание курсов без `if/else` в `EnrollmentService`; новый тип курса добавляется новой фабрикой |
| **Strategy** | `GradingStrategy` и реализации (`AverageGradingStrategy`, `WeightedGradingStrategy`) | Алгоритм оценки подключается и меняется независимо от сервиса записи |
| **Adapter** | `StripePaymentAdapter implements PaymentGateway` оборачивает `ExternalPaymentApi` | Изоляция бизнес-логики от конкретного платёжного провайдера |
| **Observer** | `DomainEventPublisher` уведомляет `EmailNotifier`, `SmsNotifier` через `DomainEventListener` | Уведомления отделены от сценариев; новый канал — новый слушатель |
| **Facade** (доп.) | `EnrollmentService` — единая точка входа для клиента | Упрощение API и устранение дублирования шагов оркестрации |
| **Repository** (доп.) | `CourseRepository`, `UserRepository` | Единое место доступа к данным (DRY) |

Паттерны Factory Method, Strategy, Adapter и Observer **напрямую закрывают** проблемы из условия. Facade и Repository усиливают разделение ответственности и DRY.

---

## 4. Соответствие проблем и решений

| Проблема | Решение | Используемый паттерн | Обоснование |
|----------|---------|----------------------|-------------|
| Разнородные обязанности в `CourseManager` | Выделены `EnrollmentService`, репозитории, адаптеры, нотификаторы | Facade + разделение ответственности (SRP) | Каждый класс меняется по одной причине: сценарии, хранение, оплата, уведомления |
| Создание курсов через `if/else` | Интерфейс `CourseFactory` и фабрики по типам | Factory Method | Добавление `HybridCourse` = новая фабрика, без правок сервиса |
| Жёсткий алгоритм оценки | Интерфейс `GradingStrategy`, внедрение в курс или сервис | Strategy | Для онлайн-курса — среднее, для офлайн — взвешенное; меняется конфигурацией |
| `sendEmail` внутри бизнес-методов | Публикация `CourseEnrolledEvent`, подписчики `EmailNotifier` / `SmsNotifier` | Observer | Сценарий записи не знает о канале доставки |
| Прямой вызов платёжного API | `PaymentGateway` + `StripePaymentAdapter` | Adapter | Смена провайдера — только новый адаптер |
| Дублирование логики | Общие шаги в `EnrollmentService`, доступ к данным через `CourseRepository` | Repository, DRY | Повторяющиеся операции с хранилищем в одном месте |

---

## 5. Примеры на Java

Полный иллюстративный скелет: [examples/CourseServiceExample.java](examples/CourseServiceExample.java).

Ключевые фрагменты:

```java
public interface CourseFactory {
    Course createCourse(CourseSpec spec);
}

public interface GradingStrategy {
    Grade calculateGrade(List<Score> scores);
}

public interface PaymentGateway {
    PaymentResult charge(Money amount, String userId);
}

public class EnrollmentService {
    private final CourseFactory courseFactory;
    private final PaymentGateway paymentGateway;
    private final DomainEventPublisher eventPublisher;

    public void enroll(String studentId, CourseSpec spec, Money price) {
        Course course = courseFactory.createCourse(spec);
        PaymentResult result = paymentGateway.charge(price, studentId);
        if (!result.success()) {
            throw new IllegalStateException("Оплата не прошла");
        }
        eventPublisher.publish(new CourseEnrolledEvent(studentId, course.getId()));
    }
}
```

### Сценарий расширения: новый тип курса

1. Добавить `HybridCourse implements Course`.
2. Добавить `HybridCourseFactory implements CourseFactory`.
3. Зарегистрировать фабрику в композиционном корне (DI-контейнер / фабрика фабрик).
4. **`EnrollmentService` не изменяется.**

---

## 6. Краткий вывод

Исходный `CourseManager` нарушал SRP, OCP и смешивал домен с инфраструктурой. Новая архитектура разделяет обязанности: сценарии — в `EnrollmentService`, создание объектов — в фабриках, алгоритмы оценки — в стратегиях, уведомления — в подписчиках на события, платежи — за адаптером `PaymentGateway`.

Система становится **открытой для расширения и закрытой для модификации**: новые типы курсов, каналы уведомлений и платёжные провайдеры добавляются без переписывания ядра. Благодаря зависимости от интерфейсов unit-тесты `EnrollmentService` выполняются с заглушками `PaymentGateway` и `DomainEventListener`, без реального API и почты.

Принципы **DRY** (репозитории, единая оркестрация), **KISS** (узкие интерфейсы с одной задачей) и **разделение ответственности** соблюдены.

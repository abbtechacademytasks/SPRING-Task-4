# Разбор Task 25

Task 25 выполнен агентом по просьбе пользователя. Точку для повторения Task 24 сохраняет [предыдущая заметка](../task24/LEARNING_HANDOFF.md). Для Task 25 первый пример — [SalaryServiceTests](../../src/test/java/az/iktex/organization/structure/testders/service/SalaryServiceTests.java).

1. Открой `allowsAnExactSalaryOfTenThousand`. Arrange задаёт `8000.00`, Act вызывает `raise` с `25`, Assert сверяет `10000.00`. Предскажи, что происходит при `26` и почему после ошибки у сотрудника остаётся прежняя зарплата.
2. Сравни `null`, `0` и `-2` в parameterized test. Проследи, когда Java вычисляет правую часть `||`. Один тест может выполнить строку с условием, но оставить часть ветвей без проверки.
3. Открой `BookServiceTests.createsTheSameAuthorBookLinkInBothCollections`. `when(...).thenReturn(...)` задаёт ответы зависимостей, `verify(...)` проверяет вызов, а `ArgumentCaptor` позволяет проверить содержимое переданного объекта. Найди, что именно доказывает каждое утверждение.
4. Открой `AuthServiceTests` и `TokenBlacklistServiceTests`. Сравни проверку поведения сервиса на моках с интеграционными тестами Task 24. Прямой вызов объекта сервиса проверяет Java-код. Реальный commit, rollback и особенности блокировок проверяются через Spring и PostgreSQL.
5. Запусти `serviceCoverageVerification`, открой HTML-отчёт и сравни Line, Branch, Instruction и Method. Процент измеряет выполнение кода. Сила проверки зависит от того, какие результаты и ошибки утверждает тест.

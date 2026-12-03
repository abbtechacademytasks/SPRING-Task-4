# Task 25 · Service unit tests

The Classroom assignment asks for 100% unit-test coverage of the `service` package. This report covers all 20 service source classes and the anonymous transaction synchronization callback. JaCoCo recorded zero missed items in every measured class.

| Counter | Covered | Missed |
|---|---:|---:|
| Lines | 608 | 0 |
| Branches | 208 | 0 |
| Instructions | 3,403 | 0 |
| Methods | 166 | 0 |

The dedicated task runs 234 JUnit cases. Tests instantiate services directly and replace external collaborators with Mockito mocks. The full Gradle `check` also runs the existing integration tests for Spring and PostgreSQL behavior.

With Java 25:

```powershell
.\gradlew.bat serviceCoverageVerification
```

The task produces HTML and XML under `build/reports/jacoco/serviceCoverageReport`. Open `html/index.html` and select the service package, then a class, to inspect its individual lines. The gate checks each class for missed lines, branches, instructions and methods.

![JaCoCo service package coverage](jacoco-service-coverage.jpg)

For the code walkthrough, start with [the salary calculation tests](LEARNING_HANDOFF.md).

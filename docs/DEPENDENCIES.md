# Dependency inventory

Direct Java versions are in app/pom.xml. The following licenses were checked against the resolved Maven and npm metadata and the existing React notices. Include the upstream notices when distributing builds.

| Component | Version | License |
| --- | --- | --- |
| React, ReactDOM | 18.3.1 | MIT, notices in frontend |
| PostgreSQL server, JDBC | 16.9 local, 16.11 Compose, 42.7.8 JDBC | PostgreSQL License, BSD-2-Clause for JDBC |
| Flyway Core and PostgreSQL | 11.13.2 | Apache-2.0 |
| JSON-java | 20250517 | Public domain per project metadata |
| Spring Security Crypto and Spring JCL | 6.5.6 and 6.2.12 | Apache-2.0 |
| java-otp | 0.4.0 | MIT |
| Nimbus JOSE JWT | 10.5 | Apache-2.0 |
| Angus Jakarta Mail | 2.0.4 | EPL-2.0, GPL-2.0 with Classpath Exception or EDL-1.0 as specified by upstream |
| Jakarta Activation API and Angus Activation | 2.1.3, 2.0.2 | EDL-1.0 |
| Apache Commons CSV, IO, Codec | 1.14.1, 2.20.0, 1.19.0 | Apache-2.0 |
| Jackson annotations, core, databind | 2.19.1 | Apache-2.0 |
| Checker Qual | 3.49.5 | MIT |
| JUnit Jupiter and platform | 5.13.4 and 1.13.4 | EPL-2.0 |
| JUnit 4 test dependency | 4.13.2 | EPL-1.0 |
| GreenMail | 2.1.5 | Apache-2.0 |
| SLF4J API, API Guardian, OpenTest4J | 1.7.36, 1.1.2, 1.3.0 | MIT, Apache-2.0, Apache-2.0 |
| esbuild and Playwright Core | 0.25.12 and 1.56.1 | MIT and Apache-2.0 |
| OpenJDK, Maven and Node | 21, 3.9.11 and 22.20.0 locally | GPL-2.0 with Classpath Exception, Apache-2.0 and MIT respectively |
| Mailpit | 1.27.8 Compose | MIT |

No paid service is needed to build or run the synthetic checks. The Compose build uses Node 22.18.0, Maven 3.9.11 and a Java 21 runtime. Container image tags are not immutable digests. Pin reviewed image digests and scan the resolved dependency graph before rollout.

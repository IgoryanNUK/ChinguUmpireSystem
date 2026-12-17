# Chingu Umpire System

## Collaboration
- User reviews and tests changes locally in IntelliJ IDEA. Do not commit, push, create PRs or modify remote GitHub without explicit permission.
- Small, testable stages. Explain changed files, verification and known limitations. Do not claim tests were run when they were not.
- Preserve working hardware/referee functionality, existing server contracts and migration history. No destructive changes to tournament databases.

## Architecture
- Java 21, Maven multimodule, JavaFX 21.0.8, FXML, CSS. Server: Spring Boot, PostgreSQL, Flyway; one database per tournament plus system database.
- One server serves one active tournament at a time. Client consumes REST API `/api/v1`; never connects directly to PostgreSQL.
- Roles: SECRETARY (password), CHIEF_JUDGE and ARBITER (six-digit codes); server is authoritative for authorization. Do not equate role with local OS server administration.
- Full installation includes local server management; client-only installation has no local management. Server lifetime is independent of client window. Windows service is the production goal; separate Java process for development.
- Entry: “Войти как секретарь” and “Войти по коду”, without descriptive text below. Full installation secretary chooses local or network; client-only skips that selection. Remember last successful server; use automatic UDP discovery and manual address fallback; don't send credentials to untrusted discovery endpoints. HTTP on trusted LAN only until authenticated TLS is implemented.
- Keep port and technical settings accessible but out of main flows. Do not store passwords/codes/tokens in preferences or log them. UI thread must not block on network/process operations.

## Visual design
- Full name Chingu Umpire System; abbreviate only if space requires. Use approved graphic logo once available; do not invent alternatives.
- Use existing theme.css variables and components.css. Accent #7047C9 (light) / #A78BFA (dark). Both themes required. Inter if available, existing Segoe UI fallback.
- Professional, compact, restrained desktop interface: no gradients, glass, excessive cards/rounding, decorative labels or redundant text. Functional colors; red and blue signify scoring corners in referee UI.
- Russian interface; use clear action labels, keyboard navigation, accessible labels, honest connection status and actionable errors.

## Current implementation sequence
1.1 startup navigation, installation mode and client preferences; 1.2 HTTP and connection state; 1.3 UDP discovery; 1.4 local process management; 1.5 auth and roles; 2.1 tournaments. Later registry/import, categories, totalnik, draw/brackets, mats, referee integration and results/Excel export. Do not skip ahead without agreement.

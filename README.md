# VibeChat — Backend API & WebSocket Server

![Java](https://img.shields.io/badge/Java-Backend-ED8B00?logo=openjdk&logoColor=white)
![WebSocket](https://img.shields.io/badge/WebSocket-Real--time-7C3AED)
![Hibernate](https://img.shields.io/badge/Hibernate-4.3-59666C?logo=hibernate&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-Database-4479A1?logo=mysql&logoColor=white)
![Version](https://img.shields.io/badge/version-1.0-7C3AED)

**VibeChat Backend is a Java-based server for a real-time mobile messaging application.** It provides HTTP APIs for registration and authentication, a token-authenticated WebSocket endpoint for chat communication, and relational data persistence using Hibernate ORM and MySQL.

This repository is the server-side component of VibeChat, developed as a software engineering portfolio project with a React Native mobile client.

## Core Features

- Account registration and duplicate phone number checking.
- Six-digit OTP generation with `SecureRandom` and HMAC-SHA256 hashing.
- OTP expiration, resend cooldown, verification attempt limits and one-time use.
- Random authentication tokens stored as SHA-256 hashes, with session validation and revocation.
- WebSocket authentication using server-validated tokens rather than client-supplied sender IDs.
- One-to-one text message persistence, conversation history and contact management.
- Message status events (SENT, DELIVERED, READ) and unread message counts.
- User profile data and online/offline status handling.
- DTO-based responses for chat messages and selected user data.

Core registration, development OTP sign-in and two-device messaging have been manually exercised. Additional security, privacy and reliability testing is required before public deployment.

## Technology Stack

| Technology | Purpose |
| --- | --- |
| Java | Server-side application logic |
| Java Servlets (`javax.servlet`) | HTTP endpoints |
| Java WebSocket API (`javax.websocket`) | Bidirectional communication |
| Hibernate ORM 4.3.1 | Entity mapping and persistence |
| MySQL 8 / MySQL Connector/J | Relational database and JDBC connectivity |
| Gson | JSON serialization |
| GlassFish Server 5 | Local Java EE deployment |
| NetBeans | Backend development environment |

## Architecture

```mermaid
flowchart TD
    Client[React Native mobile client] --> HTTP[HTTP controllers]
    Client <--> WS[ChatEndPoint /chat]
    HTTP --> OTP[OTPService]
    HTTP --> Token[AuthTokenService]
    WS --> Token
    WS --> Chat[ChatService]
    WS --> User[UserService]
    OTP --> ORM[Hibernate ORM]
    Token --> ORM
    Chat --> ORM
    User --> ORM
    ORM --> DB[(MySQL)]
```

## Project Structure

```text
src/java/
├── controller/       # Registration, OTP and session endpoints
├── dto/              # Data transfer objects
├── entity/           # Hibernate entity classes and enums
├── service/          # OTP and authentication token logic
├── socket/           # WebSocket endpoint and chat/user/profile services
├── util/             # Hibernate session factory
└── hibernate.cfg.xml # Database configuration
```

## Database Design

The `vibechat` database contains five core tables:

| Table | Responsibility |
| --- | --- |
| `user` | Account information and presence status |
| `chat` | Sender, recipient, message content, timestamps and status |
| `friend_list` | Contact relationships and display names |
| `verification_code` | Hashed OTP, expiration, attempts and request limits |
| `auth_token` | Hashed session tokens, associated users and expiration |

Each chat references a sender and recipient. Contact relationships are directional. Verification records are associated with individual users, while a user can have multiple stored authentication tokens.

## Local Setup

### 1. Prerequisites

- NetBeans with Java web application support
- GlassFish Server 5 and a compatible JDK (Java 8 for the tested legacy GlassFish runtime)
- MySQL Server and a compatible Connector/J driver
- Project libraries: Hibernate 4.3.1, Gson and the required Java EE APIs

Use the full backend project with its NetBeans build configuration and libraries.

### 2. Create the database

```sql
CREATE DATABASE IF NOT EXISTS vibechat
    CHARACTER SET utf8mb4;
```

Configure `src/java/hibernate.cfg.xml` with your local database URL and credentials. For example:

```xml
<property name="hibernate.connection.driver_class">com.mysql.cj.jdbc.Driver</property>
<property name="hibernate.connection.url">jdbc:mysql://localhost:3306/vibechat</property>
<property name="hibernate.connection.username">YOUR_DB_USER</property>
<property name="hibernate.connection.password">YOUR_DB_PASSWORD</property>
```

Use a dedicated local database user when possible. Keep actual credentials outside version control; the legacy configuration reads values from XML unless environment-based overrides have been implemented.

For local development, the project uses `hibernate.hbm2ddl.auto=update`. Hibernate initializes the schema when the session factory is first accessed. Verify that all five tables and the intended foreign-key and uniqueness constraints exist; do not rely on automatic schema updates for production migrations.

If MySQL Connector/J reports `Public Key Retrieval is not allowed`, the following URL is a **localhost-only development workaround**:

```xml
<property name="hibernate.connection.url">jdbc:mysql://localhost:3306/vibechat?useSSL=false&amp;allowPublicKeyRetrieval=true</property>
```

For deployed databases, configure verified TLS instead of allowing unverified public-key retrieval.

### 3. Configure OTP development settings

The OTP service reads a Base64-encoded secret from the server environment. On Windows PowerShell, generate and save a local secret without printing it:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$secret = [Convert]::ToBase64String($bytes)
[Environment]::SetEnvironmentVariable("VIBECHAT_OTP_SECRET", $secret, "User")
$rng.Dispose()
```

Generate this secret once for a new development environment; retain an existing configured secret rather than replacing it unnecessarily.

Enable the local OTP flow only while testing on a trusted environment:

```powershell
[Environment]::SetEnvironmentVariable("VIBECHAT_OTP_DEV_MODE", "true", "User")
```

Restart NetBeans and GlassFish after changing environment variables. Keep public tunnels disabled. Obtain test OTP values through the server debugger; do not return them in API responses or print them in production logs. No SMS gateway is currently integrated.

### 4. Build and deploy

1. Start MySQL.
2. Open the complete project in NetBeans and select GlassFish Server as the runtime.
3. Run **Clean and Build**.
4. Run or debug the project and verify that it deploys under the `/VibeChat` context.

Example local base URL:

```text
http://localhost:8080/VibeChat
```

## HTTP API Overview

Paths below are relative to `/VibeChat`. Registration and OTP requests accept form URL-encoded parameters in the current text-only registration flow.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/UserController` | Register an account (`firstName`, `lastName`, `countryCode`, `contactNo`) |
| POST | `/CheckContactController` | Check account existence by phone number |
| POST | `/SignInController` | Request a development OTP |
| POST | `/VerifyOTPController` | Verify OTP and issue an authentication token |
| GET | `/SessionController` | Validate a bearer token and resolve user identity |
| DELETE | `/SessionController` | Revoke a bearer token |

Session requests use the header `Authorization: Bearer <token>`. The authenticated profile patch, if included in the repository, additionally provides `/MyProfileController` for reading and editing profile information and uploading a photo.

### OTP and Token Configuration

| Setting | Value in the current implementation |
| --- | --- |
| OTP length | 6 digits |
| OTP validity | 5 minutes |
| Resend cooldown | 60 seconds |
| Verification attempts | 5 per OTP |
| Request limit | 5 per hourly request window |
| Token validity | 7 days |

## WebSocket Communication

Local WebSocket endpoint:

```text
ws://localhost:8080/VibeChat/chat
```

The client sends an authentication message after opening the connection:

```json
{
  "type": "authenticate",
  "token": "<session-token>"
}
```

Once the server responds with `auth_success`, the client can send chat requests. The server resolves the sender from the verified session identity.

| Client event | Purpose |
| --- | --- |
| `get_chat_list` | Retrieve conversation summaries |
| `get_single_chat` | Retrieve conversation history |
| `send_message` | Save and distribute a text message |
| `message_delivered` | Acknowledge receipt of a message |
| `message_read` | Acknowledge viewing a message |
| `get_friend_data` | Retrieve friend details |
| `get_all_users` | Retrieve active contacts |
| `save_new_contact` | Add or update a contact |
| `set_user_profile` | Request current user profile data |

Example send request:

```json
{
  "type": "send_message",
  "toUserId": 2,
  "message": "Hello from VibeChat!"
}
```

Message status notifications use the `message_status` event. Only the receiving user is permitted to acknowledge delivery or reading; status transitions must not move backward.

## Security and Current Limitations

- OTP values and session tokens are stored as hashes; raw credentials must never be committed or exposed in logs.
- Real SMS delivery and registration phone-ownership verification are not implemented in this local portfolio version.
- The application is not production-ready: public endpoint hardening, contact/privacy authorization, reconnection, offline delivery synchronization and broader testing are still required.
- Photo upload/persistence and profile endpoint integration depend on the profile implementation included in the final repository.
- Use HTTPS/WSS for deployment, rotate any previously exposed credentials, and migrate legacy server/ORM dependencies before production use.
- Disabling development OTP mode currently disables the OTP endpoints until a real delivery flow is implemented.

## Testing

For a local demonstration, register two distinct test users, verify their OTPs, connect both mobile clients, and exchange messages. Check message history, status transitions, unread counts, invalid OTP rejection and session revocation. Do not share actual test tokens, phone numbers or OTP secrets in screenshots.

---

**VibeChat v1.0** · Software Engineering Portfolio Project

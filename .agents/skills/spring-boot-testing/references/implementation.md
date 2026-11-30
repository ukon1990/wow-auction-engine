# Controller integration pattern

`MVCIntegrationTest` starts the application with the real `SecurityConfig` and the MariaDB Testcontainer inherited
from `IntegrationTestBase`. `JwtDecoder` and the Cognito `UserService` are `@MockitoBean`s, so every MVC test shares
one Spring context.

- `Actor(subject, groups)` describes the caller; the base class provides `user` (`test-user`, no groups) and `admin`
  (`test-admin`, group `admin`). Pass `actor = null` for an anonymous request.
- `mvcGet(path, actor)`, `mvcPost(path, body, actor)`, `mvcPut`, `mvcPatch`, `mvcDelete` set the `/api` context path,
  serialise `body` as JSON, attach a JWT with `cognito:groups`, and complete async dispatch for suspend handlers.
  Paths therefore start with `/api`.

Shape of a user-owned resource test (abridged from `profile/ProfileControllerIntegrationTest.kt`):

```kotlin
class ProfileControllerIntegrationTest : MVCIntegrationTest() {
    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val owner = Actor(subject = "user-a")
    private val otherUser = Actor(subject = "user-b")

    @Test
    fun `profile endpoints reject anonymous callers`() {
        mvcGet("/api/profile/characters", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `user cannot read another users character`() {
        val tree = ProfessionProfileTestFixtures.seedMinimalProfessionTree(jdbcTemplate)
        val characterId = ProfessionProfileTestFixtures.insertOwnedCharacter(jdbcTemplate, "user-a", "Owner")

        mvcGet("/api/profile/characters/$characterId/professions/${tree.professionId}", otherUser)
            .andExpect(status().isNotFound)
    }
}
```

Shape of an admin endpoint test:

```kotlin
class AdminThingControllerTest : MVCIntegrationTest() {
    @Test
    fun `non-admin users are forbidden`() {
        mvcGet("/api/admin/things", user).andExpect(status().isForbidden)
    }

    @Test
    fun `anonymous callers are unauthorized`() {
        mvcGet("/api/admin/things", actor = null).andExpect(status().isUnauthorized)
    }

    @Test
    fun `admin creates a thing`() {
        mvcPost("/api/admin/things", mapOf("name" to "Draconic Augment Rune"), admin)
            .andExpect(status().isCreated)
    }
}
```

The admin paths above illustrate the pattern; take the real ones from `openapi/paths/*.yml`.

For POST/PUT/PATCH, check both the response and that rejected requests left persisted state unchanged. Validation
and authorization failures should answer `application/problem+json`.

## Commands

```bash
cd backend && ./mvnw test -Dtest='*ControllerTest'   # Docker required
cd backend && ./mvnw -B -ntp verify
```

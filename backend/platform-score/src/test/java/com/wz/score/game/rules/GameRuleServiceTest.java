package com.wz.score.game.rules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GameRuleServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private GameRuleService service;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        jdbc = context.getBean(JdbcTemplate.class);
        service = context.getBean(GameRuleService.class);
        jdbc.execute("CREATE TABLE game_catalog(game_code VARCHAR(32) PRIMARY KEY)");
        // H2's JSON JDBC string conversion differs from MySQL, so use text storage for JSON values.
        jdbc.execute("""
                CREATE TABLE game_rule_draft(game_code VARCHAR(32) PRIMARY KEY, schema_version INT,
                    rules_json VARCHAR(10000), revision BIGINT, updated_by VARCHAR(64), updated_at TIMESTAMP)
                """);
        jdbc.execute("""
                CREATE TABLE game_rule_version(id BIGINT PRIMARY KEY, game_code VARCHAR(32), version_no INT,
                    schema_version INT, algorithm_version VARCHAR(64), rules_json VARCHAR(10000), rules_hash CHAR(64),
                    created_by VARCHAR(64), created_at TIMESTAMP, reason VARCHAR(255), UNIQUE(game_code, version_no))
                """);
        jdbc.execute("""
                CREATE TABLE game_rule_active(game_code VARCHAR(32) PRIMARY KEY, active_version_id BIGINT,
                    revision BIGINT, updated_at TIMESTAMP)
                """);
        jdbc.execute("""
                CREATE TABLE control_audit(id BIGINT PRIMARY KEY, action VARCHAR(32), policy_id BIGINT,
                    hand_id BIGINT, user_id BIGINT, actor VARCHAR(64), detail VARCHAR(20000), created_at TIMESTAMP)
                """);
        for (String game : GameRuleValidator.supportedGames()) {
            jdbc.update("INSERT INTO game_catalog(game_code) VALUES(?)", game);
        }
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void newRulesDoNotChangeAnExistingHand() {
        jdbc.execute("""
                CREATE TABLE game_round_rule(game_code VARCHAR(32), round_id BIGINT, version_no INT,
                    rules_hash CHAR(64), rules_json VARCHAR(10000), max_payout INT, created_at TIMESTAMP,
                    PRIMARY KEY(game_code, round_id))
                """);
        var rules = new JdbcRoundRules(jdbc, mapper, context.getBean(ObservingRepository.class), 4);
        rules.start("holdem", 42L, 700);
        var draft = defaults("holdem");
        draft.put("rakeBps", 123);
        service.saveDraft("holdem", 0, draft, "admin");
        service.publish("holdem", 1, 0, "new", "admin");
        assertEquals(123, rules.start("holdem", 43L, 800).number("rakeBps"));
        assertEquals(400, rules.forRound("holdem", 42L, 1000).number("rakeBps"));
        assertEquals(700, rules.forRound("holdem", 42L, 1000).maxPayout());
        jdbc.update("UPDATE game_round_rule SET rules_hash = 'bad' WHERE round_id = 43");
        assertThrows(IllegalStateException.class, () -> rules.forRound("holdem", 43L, 900));
    }

    @Test
    void publishesDetectsRevisionConflictsAndRollbackCreatesNewVersion() throws Exception {
        assertTrue(service.get("holdem").runtimeIntegrated());
        assertNull(service.get("holdem").draft());
        Map<String, Object> first = defaults("holdem");
        service.saveDraft("holdem", 0, first, "admin#1");
        assertConflict(() -> service.saveDraft("holdem", 0, first, "admin#1"));
        assertConflict(() -> service.publish("holdem", 0, 0, "stale draft", "admin#1"));
        GameRuleModels.RulesState published = service.publish("holdem", 1, 0, "first", "admin#1");
        assertEquals(1, published.activeRevision());
        assertEquals(1, published.active().version());
        Map<String, Object> second = defaults("holdem");
        second.put("rakeBps", 700);
        service.saveDraft("holdem", 1, second, "admin#1");
        assertConflict(() -> service.publish("holdem", 2, 0, "stale active", "admin#1"));
        GameRuleModels.RulesState secondPublished = service.publish("holdem", 2, 1, "second", "admin#1");
        String reason = "restore \"first\"\n\twith controls";
        GameRuleModels.RulesState rolled = service.rollback("holdem", published.active().id(), 2, reason, "admin#1");
        assertEquals(3, rolled.activeRevision());
        assertEquals(3, rolled.active().version());
        assertNotEquals(published.active().id(), rolled.active().id());
        assertEquals(published.active().rules(), rolled.active().rules());
        assertEquals(published.active().rulesHash(), rolled.active().rulesHash());
        assertEquals(700, rolled.draft().rules().get("rakeBps").intValue());
        assertConflict(() -> service.rollback("holdem", published.active().id(), 2, "stale", "admin#1"));
        assertEquals(List.of(3, 2, 1), service.versions("holdem", 50, 0).stream().map(GameRuleModels.Version::version).toList());
        List<String> audits = jdbc.queryForList("SELECT detail FROM control_audit ORDER BY id", String.class);
        assertEquals(5, audits.size());
        JsonNode draftAudit = mapper.readTree(audits.getFirst());
        assertEquals("SAVE_DRAFT", draftAudit.get("operation").textValue());
        assertTrue(draftAudit.get("before").isNull());
        assertEquals(GameRuleValidator.hash(published.draft().rules()), draftAudit.get("afterRulesHash").textValue());
        JsonNode audit = mapper.readTree(audits.getLast());
        assertEquals("ROLLBACK", audit.get("operation").textValue());
        assertEquals(secondPublished.active().id(), audit.at("/before/id").textValue());
        assertEquals(2, audit.get("beforeVersion").intValue());
        assertEquals(3, audit.get("afterVersion").intValue());
        assertEquals(secondPublished.active().rulesHash(), audit.get("beforeRulesHash").textValue());
        assertEquals(published.active().rulesHash(), audit.get("afterRulesHash").textValue());
        assertEquals(reason, audit.get("reason").textValue());
        assertEquals(published.active().id(), audit.at("/after/sourceVersionId").textValue());
    }

    @Test
    void auditFailureRollsBackDraftPublishAndRollback() {
        Map<String, Object> first = defaults("holdem");
        service.saveDraft("holdem", 0, first, "admin#1");
        GameRuleModels.RulesState published = service.publish("holdem", 1, 0, "first", "admin#1");
        Map<String, Object> second = defaults("holdem");
        second.put("rakeBps", 700);
        jdbc.execute("ALTER TABLE control_audit ADD CONSTRAINT reject_audit CHECK (actor <> 'reject')");
        assertThrows(RuntimeException.class, () -> service.saveDraft("holdem", 1, second, "reject"));
        assertEquals(1, service.get("holdem").draft().revision());
        assertEquals(500, service.get("holdem").draft().rules().get("rakeBps").intValue());
        assertThrows(RuntimeException.class, () -> service.publish("holdem", 1, 1, "fail publish", "reject"));
        assertThrows(RuntimeException.class, () -> service.rollback("holdem", published.active().id(), 1, "fail rollback", "reject"));
        assertEquals(1, service.get("holdem").activeRevision());
        assertEquals(published.active().id(), service.get("holdem").active().id());
        assertEquals(1, service.versions("holdem", 50, 0).size());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM control_audit", Integer.class));
    }

    @Test
    void validatesCatalogAndPaginationAndReadTransaction() {
        assertFalse(context.getBean(ObservingRepository.class).readOnlyObserved);
        service.get("holdem");
        assertTrue(context.getBean(ObservingRepository.class).readOnlyObserved);
        assertEquals(0, context.getBean(ObservingRepository.class).lockCalls);
        BizException unsupported = assertThrows(BizException.class, () -> service.get("unknown"));
        assertEquals(ErrorCode.BAD_REQUEST, unsupported.getErrorCode());
        jdbc.update("DELETE FROM game_catalog WHERE game_code = 'slot'");
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(BizException.class, () -> service.get("slot")).getErrorCode());
        assertThrows(BizException.class, () -> service.versions("holdem", 51, 0));
        assertThrows(BizException.class, () -> service.versions("holdem", 50, -1));
        assertThrows(BizException.class, () -> service.rollback("holdem", "bad", 0, "reason", "admin"));
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(BizException.class,
                () -> service.rollback("holdem", "123", 0, "reason", "admin")).getErrorCode());
    }

    private Map<String, Object> defaults(String code) {
        return mapper.convertValue(GameRuleValidator.defaults(code), new TypeReference<>() { });
    }

    private void assertConflict(Runnable operation) {
        assertEquals(ErrorCode.CONFLICT, assertThrows(BizException.class, operation::run).getErrorCode());
    }

    static class ObservingRepository extends GameRuleRepository {
        boolean readOnlyObserved;
        int lockCalls;

        ObservingRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
            super(jdbc, new SnowflakeIdGenerator(1, 1), mapper);
        }

        @Override
        public boolean gameExists(String code) {
            readOnlyObserved = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
            return super.gameExists(code);
        }

        @Override
        public void lockGame(String code) {
            lockCalls++;
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            super.lockGame(code);
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class TestConfig {
        @Bean
        DataSource dataSource() {
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        ObservingRepository repository(JdbcTemplate jdbc) {
            return new ObservingRepository(jdbc, new ObjectMapper());
        }

        @Bean
        GameRuleService service(ObservingRepository repository) {
            return new GameRuleService(repository, new ObjectMapper(), 5);
        }
    }
}

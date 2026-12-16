package com.wz.admin.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.admin.repo.HandAdminRepository;
import com.wz.admin.repo.PolicyRepository;
import com.wz.auth.rbac.PermissionInterceptor;
import com.wz.auth.repo.UserRepository;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.GlobalExceptionHandler;
import com.wz.common.rbac.RbacPermissions;
import com.wz.deal.DealPipeline;
import com.wz.deal.policy.DealPolicy;
import com.wz.room.config.RoomConfig;
import com.wz.score.game.GameCodes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminControllerTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private PolicyRepository policyRepository;
    private HandAdminRepository handAdminRepository;
    private UserRepository userRepository;
    private DealPipeline dealPipeline;
    private JdbcTemplate jdbcTemplate;
    private RoomConfig.MutableKillSwitch killSwitch;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        policyRepository = mock(PolicyRepository.class);
        handAdminRepository = mock(HandAdminRepository.class);
        userRepository = mock(UserRepository.class);
        dealPipeline = mock(DealPipeline.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        killSwitch = new RoomConfig.MutableKillSwitch(true);

        AdminController controller = new AdminController(
                policyRepository, handAdminRepository, userRepository, dealPipeline, jdbcTemplate, killSwitch);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new PermissionInterceptor())
                .build();
    }

    @Test
    void killSwitchRoutesEnforcePermissionsAuditAndLiveStats() throws Exception {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class))).thenReturn(12L);

        mvc.perform(get("/api/admin/kill-switch"))
                .andExpect(status().isForbidden());

        JsonNode initialSwitch = mapper.readTree(mvc.perform(get("/api/admin/kill-switch")
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, initialSwitch.get("code").intValue());
        assertTrue(initialSwitch.get("data").get("killSwitchEnabled").booleanValue());

        mvc.perform(post("/api/admin/kill-switch?enabled=false")
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isForbidden());

        JsonNode paused = mapper.readTree(mvc.perform(post("/api/admin/kill-switch?enabled=false")
                        .requestAttr("nickname", "ops")
                        .requestAttr("userId", 9L)
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, paused.get("code").intValue());
        assertFalse(paused.get("data").get("killSwitchEnabled").booleanValue());
        assertFalse(killSwitch.enabled());
        verify(policyRepository).audit(0, 0, 0, "ops#9", "KILL_SWITCH", "{\"enabled\":false}");

        mvc.perform(get("/api/admin/stats")
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isForbidden());

        JsonNode statsPaused = mapper.readTree(mvc.perform(get("/api/admin/stats")
                        .requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, statsPaused.get("code").intValue());
        assertFalse(statsPaused.get("data").get("killSwitchEnabled").booleanValue());
        assertEquals(12L, statsPaused.get("data").get("hands").longValue());

        // Simulate multi-instance toggle without invalidating local statsCache
        killSwitch.setEnabled(true);
        JsonNode statsLive = mapper.readTree(mvc.perform(get("/api/admin/stats")
                        .requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertTrue(statsLive.get("data").get("killSwitchEnabled").booleanValue());
        // DB counts remain served from the 15s cache (5 queries total from the first /stats call)
        verify(jdbcTemplate, times(5)).queryForObject(anyString(), eq(Long.class));

        JsonNode resumed = mapper.readTree(mvc.perform(post("/api/admin/kill-switch?enabled=true")
                        .requestAttr("nickname", "ops")
                        .requestAttr("userId", 9L)
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertTrue(resumed.get("data").get("killSwitchEnabled").booleanValue());
        verify(policyRepository).audit(0, 0, 0, "ops#9", "KILL_SWITCH", "{\"enabled\":true}");
    }

    @Test
    void policyStatsRequiresStatsReadPermissionAndReturnsRepositoryStats() throws Exception {
        mvc.perform(get("/api/admin/policies/stats")
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(policyRepository);

        when(policyRepository.hitStats()).thenReturn(List.of(
                new PolicyRepository.PolicyHitStats(101L, 3L, 12L, 10L, 6L, 0.6),
                new PolicyRepository.PolicyHitStats(102L, 1L, 2L, 0L, 0L, null)
        ));

        JsonNode res = mapper.readTree(mvc.perform(get("/api/admin/policies/stats")
                        .requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, res.get("code").intValue());
        JsonNode data = res.get("data");
        assertEquals(2, data.size());
        assertEquals(101L, data.get(0).get("policyId").longValue());
        assertEquals(3L, data.get(0).get("todayHits").longValue());
        assertEquals(12L, data.get(0).get("sevenDayHits").longValue());
        assertEquals(10L, data.get(0).get("settledHits").longValue());
        assertEquals(6L, data.get(0).get("targetWins").longValue());
        assertEquals(0.6, data.get(0).get("actualWinrate").doubleValue(), 1e-9);
        assertTrue(data.get(1).get("actualWinrate").isNull());
    }

    @Test
    void createPolicyValidatesAndDefaultsGameModeAndHitRate() throws Exception {
        when(policyRepository.findConflict(any())).thenReturn(Optional.empty());
        when(policyRepository.create(any(), anyString())).thenReturn(201L, 202L, 203L);

        // Omitted gameMode and hitRate -> default ALL and 1.0
        String defaultPayload = """
                {
                  "name": "默认模式策略",
                  "gameCode": "ddzz",
                  "targetType": "NEWBIE",
                  "targetValue": "5",
                  "winrateMin": 0.55,
                  "winrateMax": 0.65,
                  "maxSwaps": 4,
                  "cooldownWindow": 10,
                  "cooldownMax": 5,
                  "dailyQuota": 100,
                  "priority": 10,
                  "status": "ACTIVE"
                }
                """;
        JsonNode createdDefault = mapper.readTree(mvc.perform(post("/api/admin/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(defaultPayload)
                        .requestAttr("nickname", "admin")
                        .requestAttr("userId", 1L)
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_WRITE)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, createdDefault.get("code").intValue());

        ArgumentCaptor<DealPolicy> captor = ArgumentCaptor.forClass(DealPolicy.class);
        verify(policyRepository).create(captor.capture(), eq("admin#1"));
        assertEquals(DealPolicy.MODE_ALL, captor.getValue().gameMode());
        assertEquals(1.0, captor.getValue().hitRate(), 1e-9);

        // Explicit CLASSIC & NO_SHUFFLE + hitRate
        for (String mode : List.of("classic", "NO_SHUFFLE")) {
            String modePayload = """
                    {
                      "name": "模式策略",
                      "gameCode": "ddzz",
                      "gameMode": "%s",
                      "targetType": "NEWBIE",
                      "targetValue": "5",
                      "winrateMin": 0.55,
                      "winrateMax": 0.65,
                      "hitRate": 0.75,
                      "maxSwaps": 4,
                      "cooldownWindow": 10,
                      "cooldownMax": 5,
                      "dailyQuota": 100,
                      "priority": 10,
                      "status": "ACTIVE"
                    }
                    """.formatted(mode);
            JsonNode okRes = mapper.readTree(mvc.perform(post("/api/admin/policies")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(modePayload)
                            .requestAttr("permissions", List.of(RbacPermissions.POLICY_WRITE)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertEquals(0, okRes.get("code").intValue());
        }

        // Invalid gameMode -> BAD_REQUEST (40000)
        String invalidModePayload = """
                {
                  "name": "非法模式",
                  "gameCode": "ddzz",
                  "gameMode": "TURBO",
                  "targetType": "NEWBIE",
                  "targetValue": "5",
                  "winrateMin": 0.55,
                  "winrateMax": 0.65,
                  "maxSwaps": 4,
                  "cooldownWindow": 10,
                  "cooldownMax": 5,
                  "dailyQuota": 100,
                  "priority": 10,
                  "status": "ACTIVE"
                }
                """;
        JsonNode invalidModeRes = mapper.readTree(mvc.perform(post("/api/admin/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidModePayload)
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_WRITE)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(ErrorCode.BAD_REQUEST.code(), invalidModeRes.get("code").intValue());

        // Invalid hitRate -> BAD_REQUEST (40000)
        String invalidHitRatePayload = """
                {
                  "name": "非法概率",
                  "gameCode": "ddzz",
                  "gameMode": "CLASSIC",
                  "targetType": "NEWBIE",
                  "targetValue": "5",
                  "winrateMin": 0.55,
                  "winrateMax": 0.65,
                  "hitRate": 1.2,
                  "maxSwaps": 4,
                  "cooldownWindow": 10,
                  "cooldownMax": 5,
                  "dailyQuota": 100,
                  "priority": 10,
                  "status": "ACTIVE"
                }
                """;
        JsonNode invalidRateRes = mapper.readTree(mvc.perform(post("/api/admin/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidHitRatePayload)
                        .requestAttr("permissions", List.of(RbacPermissions.POLICY_WRITE)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(ErrorCode.BAD_REQUEST.code(), invalidRateRes.get("code").intValue());

        verify(policyRepository, times(3)).create(any(), anyString());
    }

    @Test
    void previewFiltersByGameModeAndRespectsKillSwitch() throws Exception {
        DealPolicy classicPolicy = new DealPolicy(
                101L, "经典新手", GameCodes.DDZZ, DealPolicy.MODE_CLASSIC,
                "NEWBIE", "10", 0.55, 0.65, 1.0, 4, 10, 5, 100, 10, true);
        DealPolicy noShufflePolicy = new DealPolicy(
                102L, "不洗牌新手", GameCodes.DDZZ, DealPolicy.MODE_NO_SHUFFLE,
                "NEWBIE", "10", 0.60, 0.72, 1.0, 5, 10, 5, 100, 20, true);
        when(policyRepository.findActive()).thenReturn(List.of(classicPolicy, noShufflePolicy));

        JsonNode classicHit = mapper.readTree(mvc.perform(
                        get("/api/admin/policies/preview?userId=1&totalGames=2&gameMode=CLASSIC")
                                .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, classicHit.get("code").intValue());
        assertTrue(classicHit.get("data").get("hit").booleanValue());
        assertEquals(101L, classicHit.get("data").get("policyId").longValue());
        assertEquals("CLASSIC", classicHit.get("data").get("gameMode").asText());
        assertEquals("CLASSIC", classicHit.get("data").get("policyGameMode").asText());
        assertEquals(1.0, classicHit.get("data").get("hitRate").doubleValue(), 1e-9);

        JsonNode noShuffleHit = mapper.readTree(mvc.perform(
                        get("/api/admin/policies/preview?userId=1&totalGames=2&gameMode=NO_SHUFFLE")
                                .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, noShuffleHit.get("code").intValue());
        assertTrue(noShuffleHit.get("data").get("hit").booleanValue());
        assertEquals(102L, noShuffleHit.get("data").get("policyId").longValue());
        assertEquals("NO_SHUFFLE", noShuffleHit.get("data").get("gameMode").asText());
        assertEquals("NO_SHUFFLE", noShuffleHit.get("data").get("policyGameMode").asText());

        killSwitch.setEnabled(false);
        JsonNode pausedMiss = mapper.readTree(mvc.perform(
                        get("/api/admin/policies/preview?userId=1&totalGames=2&gameMode=CLASSIC")
                                .requestAttr("permissions", List.of(RbacPermissions.POLICY_READ)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(0, pausedMiss.get("code").intValue());
        assertFalse(pausedMiss.get("data").get("killSwitchEnabled").booleanValue());
        assertFalse(pausedMiss.get("data").get("hit").booleanValue());
        assertEquals("CLASSIC", pausedMiss.get("data").get("gameMode").asText());
    }
}

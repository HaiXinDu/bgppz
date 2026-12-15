package com.wz.admin.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.auth.rbac.PermissionInterceptor;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.GlobalExceptionHandler;
import com.wz.common.rbac.RbacPermissions;
import com.wz.score.game.rules.GameRuleModels;
import com.wz.score.game.rules.GameRuleService;
import com.wz.admin.rules.GameRuleInsights;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GameRuleAdminControllerTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private GameRuleService service;
    private GameRuleInsights insights;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(GameRuleService.class);
        insights = mock(GameRuleInsights.class);
        mvc = MockMvcBuilders.standaloneSetup(new GameRuleAdminController(service, insights))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new PermissionInterceptor())
                .build();
    }

    @Test
    void exposesAllRuleRoutesAndPermissionDeclarations() throws Exception {
        GameRuleModels.RulesState state = new GameRuleModels.RulesState("slot", false, null, 0, null, mapper.createObjectNode());
        when(service.get("slot")).thenReturn(state);
        when(service.saveDraft(eq("slot"), eq(0L), anyMap(), anyString())).thenReturn(state);
        when(service.validate(eq("slot"), anyMap())).thenReturn(new GameRuleModels.Validated("hash", mapper.createObjectNode()));
        when(service.publish(eq("slot"), eq(1L), eq(0L), eq("first"), anyString())).thenReturn(state);
        when(service.versions("slot", 50, 0)).thenReturn(List.of());
        when(service.rollback(eq("slot"), eq("8"), eq(1L), eq("rollback"), anyString())).thenReturn(state);

        assertEquals(0, mapper.readTree(mvc.perform(get("/api/admin/games/slot/rules")
                        .requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("code").intValue());
        mvc.perform(put("/api/admin/games/slot/rules/draft").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"rules\":{\"algorithmVersion\":\"slot-v1\"}}")
                        .requestAttr("nickname", "operator").requestAttr("userId", 17L)
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/games/slot/rules/validate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rules\":{}}")
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/games/slot/rules/publish").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedDraftRevision\":1,\"expectedActiveRevision\":0,\"reason\":\"first\"}")
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/games/slot/rules/versions")
                        .requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/games/slot/rules/rollback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"versionId\":\"8\",\"expectedActiveRevision\":1,\"reason\":\"rollback\"}")
                        .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk());
        verify(service).saveDraft(eq("slot"), eq(0L), anyMap(), eq("operator#17"));
        verify(service).validate(eq("slot"), anyMap());
        verify(service).versions("slot", 50, 0);
    }

    @Test
    void separatesSimulationAndStatisticsPermissions() throws Exception {
        String root = "/api/admin/games/slot/rules";
        String body = "{\"samples\":50,\"seed\":\"a\"}";
        mvc.perform(post(root + "/simulate").contentType(MediaType.APPLICATION_JSON).content(body)
                .requestAttr("permissions", List.of(RbacPermissions.STATS_READ))).andExpect(status().isForbidden());
        mvc.perform(get(root + "/version-stats").requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(insights);
        mvc.perform(post(root + "/simulate").contentType(MediaType.APPLICATION_JSON).content(body)
                .requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG))).andExpect(status().isOk());
        mvc.perform(get(root + "/version-stats").requestAttr("permissions", List.of(RbacPermissions.STATS_READ)))
                .andExpect(status().isOk());
        verify(insights).simulate(eq("slot"), argThat(c -> "a".equals(c.seed()) && c.samples().intValue() == 50));
        verify(insights).versionStats("slot");
    }

    @Test
    void deniesMissingPermissionAndRejectsNullBody() throws Exception {
        mvc.perform(get("/api/admin/games/slot/rules"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/games/slot/rules/draft").contentType(MediaType.APPLICATION_JSON)
                        .content("null").requestAttr("permissions", List.of(RbacPermissions.SYSTEM_CONFIG)))
                .andExpect(status().isOk());
        verifyNoInteractions(service);
    }
}

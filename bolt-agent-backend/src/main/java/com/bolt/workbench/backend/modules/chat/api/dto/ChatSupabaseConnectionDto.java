package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 仅透传旧请求中的 Supabase 连接信息，不在 Chat DTO 层解析业务含义。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatSupabaseConnectionDto {

    private Boolean isConnected;
    private Boolean hasSelectedProject;
    private CredentialsDto credentials;

    /**
     * 保留旧前端透传的 Supabase 凭据字段，后续阶段再决定消费方式。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CredentialsDto {

        private String supabaseUrl;
        private String anonKey;
    }
}

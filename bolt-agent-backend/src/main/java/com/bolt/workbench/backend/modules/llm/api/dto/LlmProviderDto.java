package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class LlmProviderDto {

    /**
     * 兼容旧前端 provider 对象，后端仅强依赖 name。
     */
    private String name;
    private String label;
    private String icon;
}

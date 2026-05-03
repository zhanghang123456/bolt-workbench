package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 兼容请求体中的运行时选项输入，但不在 DTO 层施加默认值或策略。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatRuntimeOptionsDto {

    @JsonAlias("maxLLMSteps")
    private Integer maxLlmSteps;
}

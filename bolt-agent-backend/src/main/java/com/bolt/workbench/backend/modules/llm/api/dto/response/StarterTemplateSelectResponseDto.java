package com.bolt.workbench.backend.modules.llm.api.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 新 starter template 接口只返回结构化 template/title，不再暴露 legacy 顶层 text。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StarterTemplateSelectResponseDto {

    private String template;
    private String title;
}

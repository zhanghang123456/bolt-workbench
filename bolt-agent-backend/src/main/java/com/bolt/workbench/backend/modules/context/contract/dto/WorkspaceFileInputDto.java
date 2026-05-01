package com.bolt.workbench.backend.modules.context.contract.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 保持旧前端 files map 的单项结构，供 Context 模块统一做路径和可读性过滤。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkspaceFileInputDto {

    private String type;
    private String content;
    private Boolean isBinary;
    private Boolean isLocked;
    private String lockedByFolder;
}

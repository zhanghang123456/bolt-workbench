package com.bolt.workbench.backend.modules.model.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelInfo {

    private String name;
    private String label;
    private String provider;
    private Integer maxTokenAllowed;
    private Integer maxCompletionTokens;
}

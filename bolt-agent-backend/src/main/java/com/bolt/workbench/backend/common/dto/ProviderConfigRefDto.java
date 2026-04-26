package com.bolt.workbench.backend.common.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderConfigRefDto {

    private String provider;
    private String configKey;
}

package com.bolt.workbench.backend.infrastructure.persistence.config;

import com.mybatisflex.core.BaseMapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 只扫描继承 BaseMapper 的接口，为后续生成物预留入口，同时避免误扫业务接口。
 */
@Configuration(proxyBeanMethods = false)
@MapperScan(
        basePackages = "com.bolt.workbench.backend",
        markerInterface = BaseMapper.class
)
public class MyBatisFlexConfig {
}

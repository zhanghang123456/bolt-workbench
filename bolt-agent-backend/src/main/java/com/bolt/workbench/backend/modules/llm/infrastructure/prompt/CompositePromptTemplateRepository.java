package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 组合 Prompt 仓储，优先走数据库，缺失或异常时回退到内存模板。
 */
@Slf4j
@RequiredArgsConstructor
public class CompositePromptTemplateRepository implements PromptTemplateRepository {

    private final PromptTemplateRepository dbRepository;
    private final PromptTemplateRepository inMemoryRepository;

    /**
     * 读取模板时先查 DB，保证可演进；DB 不可用或不存在时兜底内存模板。
     */
    @Override
    public Optional<PromptTemplate> findById(PromptTemplateId id) {
        try {
            Optional<PromptTemplate> fromDb = dbRepository.findById(id);
            if (fromDb.isPresent()) {
                return fromDb;
            }
            return inMemoryRepository.findById(id);
        } catch (RuntimeException ex) {
            log.warn("Prompt template lookup falls back to in-memory for id={}: {}", id.value(), ex.getMessage());
            return inMemoryRepository.findById(id);
        }
    }
}

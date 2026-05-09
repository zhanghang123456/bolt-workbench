package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/**
 * 组合 Prompt 仓储，优先走数据库，缺失或异常时回退到内存模板。
 */
@Slf4j
public class CompositePromptTemplateRepository implements PromptTemplateRepository {

    private final PromptTemplateRepository dbRepository;
    private final PromptTemplateRepository inMemoryRepository;
    private final PromptTemplateRepository emergencyRepository;

    public CompositePromptTemplateRepository(
            PromptTemplateRepository dbRepository,
            PromptTemplateRepository inMemoryRepository
    ) {
        this(dbRepository, inMemoryRepository, CompositePromptTemplateRepository::emergencyDefault);
    }

    public CompositePromptTemplateRepository(
            PromptTemplateRepository dbRepository,
            PromptTemplateRepository inMemoryRepository,
            PromptTemplateRepository emergencyRepository
    ) {
        this.dbRepository = dbRepository;
        this.inMemoryRepository = inMemoryRepository;
        this.emergencyRepository = emergencyRepository;
    }

    /**
     * 读取模板时先查 DB，保证可演进；DB 不可用或不存在时兜底内存模板。
     */
    @Override
    public Optional<PromptTemplate> findById(PromptTemplateId id) {
        try {
            Optional<PromptTemplate> fromDb = dbRepository.findById(id);
            if (fromDb.isPresent() && hasContent(fromDb.get())) {
                return fromDb;
            }
            if (fromDb.isPresent()) {
                log.warn("Prompt template id={} from database has empty content; falling back to in-memory", id.value());
            }
            return fallbackToMemoryThenEmergency(id);
        } catch (RuntimeException ex) {
            log.warn("Prompt template lookup falls back to in-memory for id={}: {}", id.value(), ex.getMessage());
            return fallbackToMemoryThenEmergency(id);
        }
    }

    @Override
    public List<PromptTemplate> findAll() {
        try {
            List<PromptTemplate> fromDb = dbRepository.findAll();
            return fromDb.isEmpty() ? inMemoryRepository.findAll() : fromDb;
        } catch (RuntimeException ex) {
            log.warn("Prompt template list falls back to in-memory: {}", ex.getMessage());
            return inMemoryRepository.findAll();
        }
    }

    @Override
    public PromptTemplate save(PromptTemplate template) {
        return dbRepository.save(template);
    }

    @Override
    public Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
        return dbRepository.findStorageIdByTemplateKey(id);
    }

    @Override
    public Optional<PromptTemplateId> findTemplateKeyByStorageId(PromptTemplateId storageId) {
        return dbRepository.findTemplateKeyByStorageId(storageId);
    }

    private Optional<PromptTemplate> fallbackToMemoryThenEmergency(PromptTemplateId id) {
        Optional<PromptTemplate> fromMemory = inMemoryRepository.findById(id);
        if (fromMemory.isPresent()) {
            return fromMemory;
        }
        log.warn("Prompt template lookup falls back to emergency default for id={}", id.value());
        return emergencyRepository.findById(id);
    }

    private boolean hasContent(PromptTemplate template) {
        return template != null && template.getContent() != null && !template.getContent().isBlank();
    }

    private static Optional<PromptTemplate> emergencyDefault(PromptTemplateId id) {
        return Optional.of(new PromptTemplate(
                id,
                PromptTemplateType.SYSTEM,
                "You are a helpful AI assistant. Respond to the user request as accurately as possible.",
                "emergency-default"));
    }
}

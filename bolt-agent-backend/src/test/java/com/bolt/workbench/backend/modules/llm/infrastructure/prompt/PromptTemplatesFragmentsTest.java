package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T04 Chat main fragment 注册回归，确保三个新片段进入内存模板表且保持 RAW 语义。
 */
class PromptTemplatesFragmentsTest {

    /**
     * 三个 T04 fragment 必须作为 CHAT_SYSTEM + RAW 内置模板注册，避免 seed 后误走占位符替换。
     */
    @Test
    void shouldRegisterChatMainCompositeFragmentsAsRawChatSystemTemplates() {
        List<PromptTemplate> builtIns = PromptTemplates.builtIns();

        assertFragment(builtIns, PromptTemplates.CHAT_MAIN_RUNTIME_CONSTRAINTS_ID, "<system_constraints>");
        assertFragment(builtIns, PromptTemplates.CHAT_MAIN_DATABASE_INSTRUCTIONS_ID, "<database_instructions>");
        assertFragment(builtIns, PromptTemplates.CHAT_MAIN_SCAFFOLD_POLICY_ID, "NEVER use `npx create-react-app`");
    }

    /**
     * native tools 模板只描述工具调用行为。
     */
    @Test
    void shouldRegisterNativeToolsProfileWithoutXmlLikeProjectActionTags() {
        PromptTemplate template = findBuiltIn(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID);

        assertThat(template.getContent())
                .contains("project_write_file")
                .contains("project_run_command")
                .contains("\"filePath\":\"workspace-relative path\"")
                .contains("\"content\":\"complete file content\"")
                .contains("\"command\":\"workspace command\"")
                .contains("MUST use native tool calls")
                .doesNotContain("<legacy_system_prompt>")
                .doesNotContain("<project_create>")
                .doesNotContain("<boltArtifact>")
                .doesNotContain("<boltAction>");
    }

    /**
     * 默认聊天模板不包含项目动作工具要求，避免普通对话触发文件写入提示。
     */
    @Test
    void shouldKeepDefaultChatProfileFreeFromProjectToolRequirements() {
        PromptTemplate template = findBuiltIn(PromptTemplates.CHAT_MAIN_SYSTEM_ID);

        assertThat(template.getContent())
                .doesNotContain("project_write_file")
                .doesNotContain("project_run_command")
                .doesNotContain("<boltArtifact>")
                .doesNotContain("<boltAction>");
    }

    /**
     * 静态访问器应与 builtIns 内容一致，保证 ChatMainPromptAdapter 与版本化 seed 读取同一份原文。
     */
    @Test
    void shouldExposeCompositeFragmentsThroughStaticAccessors() {
        assertThat(PromptTemplates.runtimeConstraintsFragment())
                .isEqualTo(findBuiltIn(PromptTemplates.CHAT_MAIN_RUNTIME_CONSTRAINTS_ID).getContent());
        assertThat(PromptTemplates.databaseInstructionsFragment())
                .isEqualTo(findBuiltIn(PromptTemplates.CHAT_MAIN_DATABASE_INSTRUCTIONS_ID).getContent());
        assertThat(PromptTemplates.scaffoldPolicyFragment())
                .isEqualTo(findBuiltIn(PromptTemplates.CHAT_MAIN_SCAFFOLD_POLICY_ID).getContent());
    }

    /**
     * 新增 fragment id 不能重复，否则 binding/hash 维度会互相覆盖。
     */
    @Test
    void shouldNotRegisterDuplicateTemplateIds() {
        List<String> ids = PromptTemplates.builtIns().stream()
                .map(template -> template.getId().value())
                .toList();

        assertThat(ids).doesNotHaveDuplicates();
    }

    /**
     * 校验单个 fragment 的类型、renderer 与稳定锚点，覆盖注册表最小契约。
     */
    private void assertFragment(List<PromptTemplate> templates, PromptTemplateId id, String stableMarker) {
        PromptTemplate template = templates.stream()
                .filter(item -> item.getId().equals(id))
                .findFirst()
                .orElseThrow();
        assertThat(template.getType()).isEqualTo(PromptTemplateType.CHAT_SYSTEM);
        assertThat(template.getRendererType()).isEqualTo(PromptRendererType.RAW);
        assertThat(template.getContent()).contains(stableMarker);
    }

    /**
     * 按模板 id 从 builtIns 中取单项，避免测试直接依赖注册顺序。
     */
    private PromptTemplate findBuiltIn(PromptTemplateId id) {
        return PromptTemplates.builtIns().stream()
                .filter(template -> template.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }
}

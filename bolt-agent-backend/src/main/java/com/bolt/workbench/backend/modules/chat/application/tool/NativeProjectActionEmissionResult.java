package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import java.util.List;
import lombok.Builder;
import lombok.Value;

/**
 * Native ProjectAction 编排结果，向后续 Chat 主链路提供事件与安全统计摘要。
 */
@Value
@Builder
public class NativeProjectActionEmissionResult {

    /** 本次 native tool calls 转换出的 ProjectAction 事件，按 sequence 升序排列。 */
    @Builder.Default
    List<ProjectActionEventDto> events = List.of();

    /** validator 接受并产出成功 ProjectAction 事件的 action 数。 */
    int acceptedActionCount;

    /** validator 或参数解析拒绝的 action 数。 */
    int rejectedActionCount;

    /** 已接受文件动作的相对路径列表，不包含文件正文。 */
    @Builder.Default
    List<String> filePaths = List.of();

    /** 已接受文件内容的 sha256 摘要列表，用于定位差异但不落正文。 */
    @Builder.Default
    List<String> contentHashes = List.of();

    /** 被拒绝 action 的 validation code，便于排查 validator rejection。 */
    @Builder.Default
    List<String> validationCodes = List.of();
}

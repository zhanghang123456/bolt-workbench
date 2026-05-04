package com.bolt.workbench.backend.codegen;

/**
 * MyBatis-Flex 代码生成执行入口，仅允许在测试/开发阶段使用。
 */
public final class MyBatisFlexCodegenRunner {

    private MyBatisFlexCodegenRunner() {
        // 工具类不允许实例化，避免被业务路径误用。
    }

    /**
     * 手动执行 codegen 的入口，默认不做生产路径内自动触发。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        // 该 runner 仅作为人工触发占位，实际生成规则以已归位代码为准。
        System.out.println("MyBatis-Flex codegen runner is test-only.");
    }
}


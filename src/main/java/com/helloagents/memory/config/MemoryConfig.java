package com.helloagents.memory.config;

import lombok.Data;

/**
 * 记忆系统配置。
 * <p>
 * 对应 Python: {@code hello_agents/memory/config.py MemoryConfig}
 */
@Data
public class MemoryConfig {

    // ==================== 工作记忆配置 ====================

    /** 工作记忆默认容量 */
    private int workingMemoryCapacity = 50;

    /** 工作记忆 TTL（分钟），超过自动过期 */
    private int workingMemoryTtlMinutes = 60;

    // ==================== 检索配置 ====================

    /** 默认检索限制 */
    private int defaultRetrievalLimit = 5;

    /** 默认最低重要性 */
    private double defaultMinImportance = 0.1;

    /** 语义搜索时向量检索的扩缩倍数 */
    private int retrievalExpansionFactor = 2;

    // ==================== 评分算法权重 ====================

    /** 向量相似度权重 */
    private double vectorScoreWeight = 0.7;

    /** 图相似度权重 */
    private double graphScoreWeight = 0.3;

    /** 时间近因性权重（与向量权重互补） */
    private double recencyWeight = 0.2;

    /** 基础重要性权重 */
    private double baseImportanceWeight = 0.8;

    /** 重要性附加权重系数 */
    private double importanceBonusFactor = 0.4;

    // ==================== 存储后端配置 ====================

    /** Qdrant URL */
    private String qdrantUrl = "http://localhost:6333";

    /** Qdrant API Key */
    private String qdrantApiKey = "";

    /** Neo4j URI */
    private String neo4jUri = "bolt://localhost:7687";

    /** Neo4j 用户名 */
    private String neo4jUsername = "neo4j";

    /** Neo4j 密码 */
    private String neo4jPassword = "hello-agents-password";

    /** MySQL 数据源配置 */
    private String mysqlUrl = "jdbc:mysql://localhost:3307/hello_agents?useUnicode=true&characterEncoding=utf8mb4&serverTimezone=Asia/Shanghai";
    private String mysqlUsername = "helloagent";
    private String mysqlPassword = "hello-agents-password";

    // ==================== 向量维度配置 ====================

    /** 文本向量维度（nomic-embed-text 实际维度） */
    private int textVectorDim = 768;

    /** 图像向量维度 */
    private int imageVectorDim = 512;

    /** 音频向量维度 */
    private int audioVectorDim = 512;

    // ==================== 构造函数 ====================

    public MemoryConfig() {
    }
}

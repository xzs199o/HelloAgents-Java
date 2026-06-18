# 记忆系统存储后端设计方案

## 整体架构

```
┌─────────────────────────────────────────────────────────────┐
│                    MemoryManager                            │
│              (统一调度，按类型路由)                            │
└──────┬──────────┬──────────┬──────────┬────────────────────┘
       │          │          │          │
       ▼          ▼          ▼          ▼
┌──────────┐ ┌──────────┐ ┌──────────┐ ┌──────────────┐
│ Working  │ │ Episodic │ │ Semantic │ │ Perceptual   │
│ Memory   │ │ Memory   │ │ Memory   │ │ Memory       │
│ (内存)   │ │(SQLite+  │ │(Neo4j+   │ │(多Qdrant集合) │
│          │ │ Qdrant)  │ │ Qdrant)  │ │              │
└──────────┘ └────┬─────┘ └────┬─────┘ └──────┬───────┘
                  │            │              │
     ┌────────────┼────────────┼──────────────┼──────────┐
     │            │            │              │          │
     ▼            ▼            ▼              ▼          ▼
┌─────────┐ ┌─────────┐ ┌─────────┐ ┌──────────┐ ┌─────────┐
│ Memory  │ │ SQLite  │ │ Qdrant  │ │ Neo4j    │ │ Ollama  │
│ Store   │ │ DocStore│ │ VecStore│ │ GraphStore│ │ Embed   │
│ (内存)   │ │ (本地)  │ │ (Docker)│ │ (Docker) │ │ (本地)   │
└─────────┘ └─────────┘ └─────────┘ └──────────┘ └─────────┘
```

---

## 一、WorkingMemory — 纯内存（维持现有设计 ✅）

**当前实现已正确，无需改动。**

| 方面 | 设计 |
|------|------|
| 存储 | 纯内存 `MemoryStore` |
| 清理 | TTL（默认 60 分钟）+ 容量上限（默认 50 条） |
| 检索 | TF-IDF + 关键词混合（`MemoryRetriever`） |

---

## 二、EpisodicMemory — SQLite + Qdrant

### 设计思路

情景记忆存储的是"具体事件"，包含大量结构化字段（时间、会话、重要性等），同时需要语义检索。因此采用：

- **SQLite**：存结构化数据（事件记录、元数据、会话索引），支持按时间/会话过滤
- **Qdrant**：存向量表示，支持语义搜索

### SQLite 表结构

```sql
CREATE TABLE episodes (
    id          TEXT PRIMARY KEY,
    session_id  TEXT NOT NULL,
    content     TEXT NOT NULL,
    importance  REAL DEFAULT 0.5,
    timestamp   TEXT NOT NULL,        -- ISO-8601
    metadata    TEXT DEFAULT '{}',    -- JSON
    created_at  TEXT DEFAULT (datetime('now'))
);

CREATE INDEX idx_episodes_session ON episodes(session_id);
CREATE INDEX idx_episodes_timestamp ON episodes(timestamp);
CREATE INDEX idx_episodes_importance ON episodes(importance);
```

### Qdrant Collection

```yaml
collection_name: episodes
vector_size: 384          # 与 nomic-embed-text 一致
distance: Cosine
payload:
  - memory_id: TEXT       # 关联 SQLite 记录
  - session_id: TEXT
  - importance: NUMBER
  - timestamp: TEXT
```

### 工作流程

```
添加情景记忆:
  1. 生成文本向量 (Ollama Embedding)
  2. 存 SQLite (结构化数据)
  3. 存 Qdrant (向量 + payload)

检索情景记忆:
  1. [可选] SQLite 结构化预过滤 (时间范围、会话ID)
  2. Qdrant 向量检索
  3. 合并评分: (向量相似度 × 0.8 + 时间近因性 × 0.2) × 重要性权重
```

---

## 三、SemanticMemory — Neo4j + Qdrant

### 设计思路

语义记忆存储的是"抽象知识"，核心在于实体之间的关联推理。因此采用：

- **Neo4j**：知识图谱，存 Entity 节点和 Relation 关系，支持 Cypher 查询和图遍历
- **Qdrant**：存文本向量，支持语义检索
- 混合检索：向量找语义相似 + 图找关联推理

### Neo4j 图模型

```
(:Memory {id, content, importance, timestamp})
  └─[:CONTAINS_ENTITY]→(:Entity {id, name, type})
  └─[:RELATED_TO]→(:Memory)

(:Entity)-[:RELATED {type, memory_id}]→(:Entity)

查询示例:
  MATCH (m:Memory)-[:CONTAINS_ENTITY]->(e:Entity)
  WHERE e.name CONTAINS '曹操'
  RETURN m.content, m.importance
  ORDER BY m.importance DESC
```

### Qdrant Collection

```yaml
collection_name: semantic_memories
vector_size: 384
distance: Cosine
payload:
  - memory_id: TEXT
  - entities: [TEXT]      # 实体 ID 列表
  - entity_count: INTEGER
  - importance: NUMBER
```

### 工作流程

```
添加语义记忆:
  1. 生成文本向量 (Ollama Embedding)
  2. 提取实体和关系 (NLP 规则或调用 LLM)
  3. 存 Neo4j (Memory节点 + Entity节点 + Relation)
  4. 存 Qdrant (向量 + 实体信息 payload)

检索语义记忆:
  1. Qdrant 向量检索 (语义相似)
  2. Neo4j 图检索 (查询中出现的实体 → 关联记忆)
  3. 混合评分: (向量相似度 × 0.7 + 图相似度 × 0.3) × 重要性权重
```

### 关键：存储后端接口抽象

```java
// 新增接口，SemanticMemory 依赖接口而非具体实现
public interface GraphStore {
    void saveMemoryNode(String memoryId, String content, double importance, Map<String, Object> metadata);
    void saveEntity(String entityId, String name, String type);
    void saveRelation(String sourceId, String targetId, String type, String memoryId);
    List<MemoryItem> findRelatedMemories(Set<String> entityNames, int limit);
}

// Neo4jGraphStore 实现上述接口
public class Neo4jGraphStore implements GraphStore {
    private final Driver driver;  // org.neo4j.driver.Driver
    // ...
}
```

---

## 四、PerceptualMemory — 多 Qdrant 集合（按模态分离）

### 设计思路

感知记忆处理的是"多模态数据"（文本、图像、音频），不同模态的向量维度不同，因此：

- **按模态分离的 Qdrant Collection**：每种模态独立集合，避免维度不匹配
- **模态推断**：根据文件扩展名或内容关键词自动判断
- **跨模态检索**：文本查询可检索图像/音频记忆（需统一向量空间）

### Qdrant Collections

```yaml
# 文本感知记忆
perceptual_text:
  vector_size: 384
  distance: Cosine

# 图像感知记忆 (未来扩展)
perceptual_image:
  vector_size: 512    # CLIP 图像编码维度
  distance: Cosine

# 音频感知记忆 (未来扩展)
perceptual_audio:
  vector_size: 512    # CLAP 音频编码维度
  distance: Cosine
```

### 工作流程

```
添加感知记忆:
  1. 推断模态 (文件后缀 / 内容关键词)
  2. 按模态选择对应的 Embedding 模型
  3. 生成向量，存入对应模态的 Qdrant Collection

检索感知记忆:
  1. 确定查询模态 (默认 text)
  2. 生成查询向量
  3. [同模态] 在目标集合中检索
  4. [跨模态] 在所有集合中检索 + 跨模态对齐
  5. 评分: (向量相似度 × 0.8 + 时间近因性 × 0.2) × 重要性权重
```

---

## 五、嵌入服务层设计

### 统一接口

```java
public interface EmbeddingService {
    float[] embed(String text);
    int getDimension();
    String getProviderName();
}
```

### 三种实现

| 实现 | 优先级 | 方式 | 维度 | 依赖 |
|------|:-----:|------|:---:|------|
| `OllamaEmbedding` | 🥇 首选（本地免费） | HTTP 调用 `http://localhost:11434/api/embeddings` | 384 (`nomic-embed-text`) | ✅ Ollama 已运行 |
| `DashScopeEmbedding` | 🥈 云端 | HTTP 调用百炼 API | 1024 (`text-embedding-v3`) | 需 API Key |
| `TFIDFEmbedding` | 🥉 兜底 | 本地计算词频向量 | 动态 | 无需外部依赖 |

### 回退策略

```
OllamaEmbedding 初始化
  ├── 成功 → 使用 Ollama
  └── 失败 → 尝试 DashScopeEmbedding
               ├── 有 API Key → 使用百炼
               └── 无 API Key → TFIDFEmbedding 兜底
```

---

## 六、Qdrant 客户端封装

### 统一接口

```java
public interface VectorStore {
    void upsertVector(String id, float[] vector, Map<String, Object> payload);
    List<ScoredVector> search(float[] queryVector, int limit, Map<String, Object> filter);
    boolean deleteVector(String id);
    String getCollectionName();
}

public record ScoredVector(String id, float score, Map<String, Object> payload) {}
```

### 实现策略

当前 Qdrant 运行在本地 Docker (`localhost:6333`)，使用 REST API 即可。有两种实现方式：

**方案 A：直接 HTTP REST（推荐，无额外依赖）**
```java
public class QdrantVectorStore implements VectorStore {
    private final String baseUrl = "http://localhost:6333";
    private final HttpClient httpClient;
    
    // 直接调用 Qdrant REST API
    // PUT /collections/{name}/points
    // POST /collections/{name}/points/search
}
```

**方案 B：gRPC 客户端（使用已添加的 io.qdrant:client 依赖）**
```java
// 利用已有依赖，但需更多配置
```

推荐方案 A，因为 Qdrant 的 REST API 足够简单，且不需要额外学习 gRPC 的复杂配置。

---

## 七、实现顺序建议

```
第一阶段（基础能力）：
  ┌──────────────────────────────────────────────┐
  │ 1. EmbeddingService 接口 + OllamaEmbedding   │  ← 先能转向量
  │ 2. VectorStore 接口 + QdrantVectorStore      │  ← 再能存向量
  │ 3. 改造 EpisodicMemory (SQLite + Qdrant)     │  ← 改造情景记忆
  └──────────────────────────────────────────────┘

第二阶段（图存储）：
  ┌──────────────────────────────────────────────┐
  │ 4. GraphStore 接口 + Neo4jGraphStore          │
  │ 5. 改造 SemanticMemory (Neo4j + Qdrant)       │  ← 改造语义记忆
  └──────────────────────────────────────────────┘

第三阶段（多模态 + 兜底）：
  ┌──────────────────────────────────────────────┐
  │ 6. 改造 PerceptualMemory (多 Qdrant 集合)     │
  │ 7. TFIDFEmbedding 兜底方案                    │
  │ 8. DashScopeEmbedding 云端方案                │
  └──────────────────────────────────────────────┘
```

---

## 八、当前状态总结

| 组件 | 当前状态 | 目标状态 | 优先级 |
|------|---------|---------|:-----:|
| `WorkingMemory` | ✅ 纯内存（正确） | ✅ 维持不变 | - |
| `MemoryStore` | ✅ 纯内存 | ✅ 作为 EpisodicMemory 的 SQLite 替代（可选） | - |
| `MemoryRetriever` | ✅ TF-IDF 检索 | ✅ 升级后可调 EmbeddingService | 低 |
| `EmbeddingService` | ❌ 缺失 | 🔧 新建接口 + Ollama 实现 | P0 |
| `VectorStore` / `QdrantVectorStore` | ❌ 缺失 | 🔧 新建接口 + REST 实现 | P0 |
| `GraphStore` / `Neo4jGraphStore` | ❌ 缺失 | 🔧 新建接口 + Driver 实现 | P1 |
| `EpisodicMemory` | ⚠️ 纯内存 | 🔧 接入 SQLite + Qdrant | P0 |
| `SemanticMemory` | ⚠️ 纯内存+模拟图 | 🔧 接入 Neo4j + Qdrant | P1 |
| `PerceptualMemory` | ⚠️ 纯内存 | 🔧 接入多 Qdrant 集合 | P2 |
| SQLite / DocStore | ❌ 缺失 | 🔧 新建（可选实现） | P1 |

# 场景契约 v1（EXP-00）

每个场景使用单独 UTF-8 JSON 文件，具有 schemaVersion（整数 1）、id（唯一非空字符串）、description（非空字符串）、given、when、then（三个对象）。
when.action 是非空操作标识。执行器必须拒绝不支持的动作、未知顶层字段、重复 JSON 键、重复场景 ID、无场景文件或预期结果不匹配。
given/when/then 内部结构由已注册动作定义。测试不得从实际输出反向生成预期值。

EXP-00 唯一动作是测试基础设施用的 bootstrap.sqliteRoundTrip：given.value 为 64 位有符号整数，when 仅包含 action，then.value 为预期持久化读取值。它不是积分业务契约。
未来业务动作及错误语义在相关阶段根据 L2 决策扩充，旧兼容格式保留。

跨语言业务契约应明确整数范围、绝对时间和精度、排序稳定性、失败语义。不将 Java 类名、异常类或 SQL 作为跨语言预期。

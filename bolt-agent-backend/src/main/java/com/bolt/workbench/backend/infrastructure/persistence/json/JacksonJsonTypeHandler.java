package com.bolt.workbench.backend.infrastructure.persistence.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

/**
 * 面向 Map/JsonNode 等 Java 对象字段的 Jackson JSON 映射器。
 * <p>当前持久化对象中的 JSONB 字段采用“预序列化 String + {@link PostgresJsonbStringTypeHandler}”模式，
 * 不应把该处理器挂到 String 类型 JSON 字段上，否则会把 JSON 字符串再次序列化成 JSON string。
 * 仅当 PO 字段重构为 Map、JsonNode 或其他 Java 对象时再启用。
 */
@Deprecated(forRemoval = false)
@RequiredArgsConstructor
public class JacksonJsonTypeHandler extends BaseTypeHandler<Object> {

    private final ObjectMapper objectMapper;

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Object parameter, JdbcType jdbcType) throws SQLException {
        try {
            ps.setObject(i, objectMapper.writeValueAsString(parameter), Types.OTHER);
        } catch (JsonProcessingException ex) {
            throw new SQLException("Failed to serialize json parameter", ex);
        }
    }

    @Override
    public Object getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return readValue(rs.getString(columnName));
    }

    @Override
    public Object getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return readValue(rs.getString(columnIndex));
    }

    @Override
    public Object getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return readValue(cs.getString(columnIndex));
    }

    private Object readValue(String raw) throws SQLException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException ex) {
            throw new SQLException("Failed to deserialize json column", ex);
        }
    }
}


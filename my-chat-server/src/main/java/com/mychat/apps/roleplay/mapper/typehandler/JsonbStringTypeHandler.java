package com.mychat.apps.roleplay.mapper.typehandler;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.postgresql.util.PGobject;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * PostgreSQL jsonb 与 JSON 字符串的通用转换器。
 * <p>角色扮演的 JSONB 列统一用 String 承载，服务层再用 Jackson 解析，避免实体上挂多种 List/Map TypeHandler。</p>
 */
public class JsonbStringTypeHandler extends BaseTypeHandler<String> {

    /** 以 PG jsonb 类型绑定 JSON 文本。 */
    @Override
    public void setNonNullParameter(PreparedStatement ps, int index, String parameter,
                                    JdbcType jdbcType) throws SQLException {
        PGobject json = new PGobject();
        json.setType("jsonb");
        json.setValue(parameter);
        ps.setObject(index, json);
    }

    /** 按列名读取 JSON 文本。 */
    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return rs.getString(columnName);
    }

    /** 按列序号读取 JSON 文本。 */
    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return rs.getString(columnIndex);
    }

    /** 从存储过程读取 JSON 文本。 */
    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getString(columnIndex);
    }
}

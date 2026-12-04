package com.campuswatch.module.identity.dal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuswatch.module.identity.dal.dataobject.AccountDO;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountMapper extends BaseMapper<AccountDO> {

    @Select(
            """
            SELECT id, login, display_name, password_hash, role, home_campus_id, active, created_at, updated_at
            FROM account
            WHERE login = #{login}
            """)
    AccountDO selectByLogin(@Param("login") String login);

    @Select(
            """
            <script>
            SELECT DISTINCT id, login, display_name, password_hash, role, home_campus_id, active, created_at, updated_at
            FROM account
            WHERE active = TRUE
              AND home_campus_id IN
              <foreach item="campusId" collection="campusIds" open="(" separator="," close=")">
                #{campusId}
              </foreach>
              AND role IN
              <foreach item="role" collection="roles" open="(" separator="," close=")">
                #{role}
              </foreach>
            ORDER BY login ASC, id ASC
            </script>
            """)
    List<AccountDO> selectActiveRecipients(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("roles") Collection<String> roles);
}

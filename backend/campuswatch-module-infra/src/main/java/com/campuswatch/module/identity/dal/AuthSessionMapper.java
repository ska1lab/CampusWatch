package com.campuswatch.module.identity.dal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuswatch.module.identity.dal.dataobject.AuthSessionDO;
import java.time.Instant;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AuthSessionMapper extends BaseMapper<AuthSessionDO> {

    @Select(
            """
            SELECT id, account_id, token_digest, created_at, expires_at, revoked_at
            FROM auth_session
            WHERE token_digest = #{tokenDigest}
            """)
    AuthSessionDO selectByTokenDigest(@Param("tokenDigest") String tokenDigest);

    @Update(
            """
            UPDATE auth_session
            SET revoked_at = #{revokedAt}
            WHERE id = #{sessionId} AND revoked_at IS NULL
            """)
    int revokeIfActive(@Param("sessionId") UUID sessionId, @Param("revokedAt") Instant revokedAt);
}

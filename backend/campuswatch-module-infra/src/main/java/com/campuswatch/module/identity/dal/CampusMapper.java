package com.campuswatch.module.identity.dal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuswatch.module.identity.dal.dataobject.CampusDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CampusMapper extends BaseMapper<CampusDO> {

    @Select(
            """
            SELECT id, code, name, time_zone, directory_version, created_at, updated_at
            FROM campus
            ORDER BY code ASC, id ASC
            """)
    List<CampusDO> selectAllOrdered();

    @Select(
            """
            SELECT c.id, c.code, c.name, c.time_zone, c.directory_version, c.created_at, c.updated_at
            FROM campus c
            INNER JOIN admin_campus_grant g ON g.campus_id = c.id
            WHERE g.admin_id = #{adminId}
            ORDER BY c.code ASC, c.id ASC
            """)
    List<CampusDO> selectAuthorizedByAdminId(@Param("adminId") UUID adminId);
}

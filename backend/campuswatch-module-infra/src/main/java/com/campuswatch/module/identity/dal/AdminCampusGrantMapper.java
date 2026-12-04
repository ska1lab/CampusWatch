package com.campuswatch.module.identity.dal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuswatch.module.identity.dal.dataobject.AdminCampusGrantDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AdminCampusGrantMapper extends BaseMapper<AdminCampusGrantDO> {

    @Select(
            """
            SELECT campus_id
            FROM admin_campus_grant
            WHERE admin_id = #{adminId}
            """)
    List<UUID> selectCampusIdsByAdminId(@Param("adminId") UUID adminId);
}

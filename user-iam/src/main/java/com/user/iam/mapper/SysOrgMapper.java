package com.user.iam.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 机构树 Mapper（数据权限的维度来源）。
 */
@Mapper
public interface SysOrgMapper {

    @Select("SELECT id, org_code, org_name, parent_id, level FROM sys_org ORDER BY level, id")
    List<OrgRow> listAll();

    @Select("SELECT id, org_code, org_name, parent_id, level FROM sys_org WHERE id = #{id}")
    OrgRow selectById(@Param("id") Integer id);

    /** 某机构的全部后代 id（含自身）——「本机构及下级」用 */
    @Select("SELECT id FROM sys_org WHERE id = #{orgId} OR parent_id = #{orgId}")
    List<Integer> selectChildren(@Param("orgId") Integer orgId);

    /** 机构是否存在 */
    @Select("SELECT COUNT(*) FROM sys_org WHERE id = #{id}")
    int countById(@Param("id") Integer id);

    @Select("SELECT COUNT(*) FROM sys_org WHERE org_code = #{code}")
    int countByCode(@Param("code") String code);

    int insertOrg(@Param("id") Integer id, @Param("code") String code, @Param("name") String name,
                  @Param("parentId") Integer parentId, @Param("level") Integer level);

    int updateOrg(@Param("id") Integer id, @Param("name") String name,
                  @Param("parentId") Integer parentId);

    int deleteOrg(@Param("id") Integer id);

    /** 机构行 */
    class OrgRow {
        private Integer id;
        private String orgCode;
        private String orgName;
        private Integer parentId;
        private Integer level;

        public Integer getId() { return id; }
        public void setId(Integer id) { this.id = id; }
        public String getOrgCode() { return orgCode; }
        public void setOrgCode(String orgCode) { this.orgCode = orgCode; }
        public String getOrgName() { return orgName; }
        public void setOrgName(String orgName) { this.orgName = orgName; }
        public Integer getParentId() { return parentId; }
        public void setParentId(Integer parentId) { this.parentId = parentId; }
        public Integer getLevel() { return level; }
        public void setLevel(Integer level) { this.level = level; }
    }
}

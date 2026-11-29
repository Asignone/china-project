package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.mapper.AdminCategoryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 平台后台 · 商品类目字典维护。
 *
 * <p><b>来源</b>：小程序 {@code admin-category} 页面的场景/工艺/工艺细分/器形/产区维护。
 * 该页面此前把整个类目树存在 {@code wx.storage}，改完只影响本机，而 C 端读的是后端
 * {@code GET /catalog/categories}——两边长期不一致。本服务把它接回真实表。
 *
 * <p><b>守住三条</b>：
 * <ol>
 *   <li>{@code category_type} 不可改：既有外键（{@code product.scene_id} 等）按类型解释含义，
 *       改类型等于让历史作品挂到错误的语义下；</li>
 *   <li>{@code craft_sub} 必须有父类目且父类目是 {@code craft}；其余类型不允许有父类目；</li>
 *   <li>删除前先数引用：有子类目或被作品/店铺/入驻申请引用 → 409 并提示"改为停用"，
 *       而不是把数据库外键异常直接抛给管理员。</li>
 * </ol>
 */
@Service
public class AdminCategoryService {

    private static final Logger log = LoggerFactory.getLogger(AdminCategoryService.class);

    private static final String ACTION_CREATE = "catalog.category.create";
    private static final String ACTION_UPDATE = "catalog.category.update";
    private static final String ACTION_ENABLED = "catalog.category.enabled";
    private static final String ACTION_DELETE = "catalog.category.delete";
    private static final String TARGET_TYPE = "catalog_category";

    private static final Set<String> TYPES = Set.of("scene", "craft", "craft_sub", "region", "vessel");
    private static final Set<String> CREATE_FIELDS = Set.of("category_code", "category_type",
            "name", "parent_id", "sort_no", "enabled", "description", "icon");
    private static final Set<String> UPDATE_FIELDS = Set.of("name", "sort_no", "enabled",
            "description", "icon");
    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_]{1,63}$");
    private static final int MAX_NAME = 64;
    private static final int MAX_DESC = 512;

    private final AdminCategoryMapper mapper;
    private final AdminOperationLogger auditLogger;

    public AdminCategoryService(AdminCategoryMapper mapper, AdminOperationLogger auditLogger) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
    }

    public List<AdminCategoryMapper.Row> list() {
        return mapper.selectAll();
    }

    @Transactional
    public AdminCategoryMapper.Row create(Map<String, Object> body) {
        requireOnly(body, CREATE_FIELDS);

        String code = requireCode(body.get("category_code"));
        String type = requireType(body.get("category_type"));
        String name = requireName(body.get("name"));
        Long parentId = body.get("parent_id") instanceof Number n ? n.longValue() : null;

        if (mapper.selectByCode(code) != null) {
            throw new BizException(ErrorCode.CONFLICT, "类目编码已存在：" + code);
        }
        if ("craft_sub".equals(type)) {
            if (parentId == null) {
                throw BizException.invalidParam("工艺细分必须指定父工艺（parent_id）");
            }
            AdminCategoryMapper.Row parent = mapper.selectById(parentId);
            if (parent == null) {
                throw BizException.notFound("父类目");
            }
            if (!"craft".equals(parent.getCategoryType())) {
                throw BizException.invalidParam("工艺细分的父类目必须是 craft 类型");
            }
        } else if (parentId != null) {
            throw BizException.invalidParam("该类型不支持父类目");
        }

        AdminCategoryMapper.Row row = new AdminCategoryMapper.Row();
        row.setCategoryCode(code);
        row.setCategoryType(type);
        row.setName(name);
        row.setParentId(parentId);
        Integer sortNo = body.get("sort_no") instanceof Number n ? n.intValue() : null;
        row.setSortNo(sortNo == null ? mapper.maxSortNo(type) + 1 : sortNo);
        row.setEnabled(!(body.get("enabled") instanceof Boolean b) || b);
        // description / icon 在库中是 NOT NULL DEFAULT ''，Java 侧不能传 null（否则 500 而不是走默认值）
        String description = optionalString(body.get("description"), MAX_DESC, "description");
        String icon = optionalString(body.get("icon"), 32, "icon");
        row.setDescription(description == null ? "" : description);
        row.setIcon(icon == null ? "" : icon);

        mapper.insert(row);
        auditLogger.logRequired(ACTION_CREATE, TARGET_TYPE, code, null,
                Map.of("type", type, "name", name,
                        "parentId", parentId == null ? "" : String.valueOf(parentId)));
        log.info("新增类目 code={} type={} name={}", code, type, name);
        return mapper.selectById(row.getId());
    }

    @Transactional
    public AdminCategoryMapper.Row update(long id, Map<String, Object> body) {
        requireOnly(body, UPDATE_FIELDS);
        AdminCategoryMapper.Row before = requireCategory(id);

        String name = body.containsKey("name") ? requireName(body.get("name")) : null;
        Integer sortNo = body.get("sort_no") instanceof Number n ? n.intValue() : null;
        Boolean enabled = body.get("enabled") instanceof Boolean b ? b : null;
        String description = body.containsKey("description")
                ? optionalString(body.get("description"), MAX_DESC, "description") : null;
        String icon = body.containsKey("icon")
                ? optionalString(body.get("icon"), 32, "icon") : null;

        int updated = mapper.update(id, name, sortNo, enabled, description, icon);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "类目已变化，请刷新后重试");
        }
        auditLogger.logRequired(ACTION_UPDATE, TARGET_TYPE, before.getCategoryCode(),
                Map.of("name", before.getName(), "sortNo", String.valueOf(before.getSortNo()),
                        "enabled", String.valueOf(before.getEnabled())),
                Map.of("fields", String.join(",", body.keySet())));
        return mapper.selectById(id);
    }

    /** 启用 / 停用：停用后 C 端字典不再返回该类目，但既有作品的外键保留（不迁数据）。 */
    @Transactional
    public AdminCategoryMapper.Row setEnabled(long id, boolean enabled) {
        AdminCategoryMapper.Row before = requireCategory(id);
        if (Boolean.valueOf(enabled).equals(before.getEnabled())) {
            throw new BizException(ErrorCode.CONFLICT, "类目已是该状态，请刷新后重试");
        }
        mapper.updateEnabled(id, enabled);
        auditLogger.logRequired(ACTION_ENABLED, TARGET_TYPE, before.getCategoryCode(),
                Map.of("enabled", String.valueOf(before.getEnabled())),
                Map.of("enabled", String.valueOf(enabled)));
        return mapper.selectById(id);
    }

    /**
     * 删除类目。
     *
     * <p>先数引用再删：数据库 RESTRICT 也能挡住，但抛出的是一句英文外键错误，
     * 管理员看不出"该怎么处理"。这里给出明确指引。
     */
    @Transactional
    public void delete(long id) {
        AdminCategoryMapper.Row before = requireCategory(id);

        long children = mapper.countChildren(id);
        if (children > 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "该类目下还有 " + children + " 个子类目，请先处理子类目或改为停用");
        }
        long refs = mapper.countReferences(id);
        if (refs > 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "该类目已被 " + refs + " 条业务数据引用，不能删除，请改为停用");
        }

        try {
            mapper.delete(id);
        } catch (DataIntegrityViolationException e) {
            // 兜底：数引用与删除之间可能被并发写入，转成可读的冲突而不是 500
            throw new BizException(ErrorCode.CONFLICT, "该类目已被引用，不能删除，请改为停用");
        }
        auditLogger.logRequired(ACTION_DELETE, TARGET_TYPE, before.getCategoryCode(),
                Map.of("type", before.getCategoryType(), "name", before.getName()), null);
        log.info("删除类目 id={} code={}", id, before.getCategoryCode());
    }

    /* ============================================================
     * 校验
     * ============================================================ */

    private AdminCategoryMapper.Row requireCategory(long id) {
        AdminCategoryMapper.Row row = mapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("类目");
        }
        return row;
    }

    private static void requireOnly(Map<String, Object> body, Set<String> allowed) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!allowed.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
    }

    private static String requireCode(Object value) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("category_code 不能为空");
        }
        String code = raw.trim();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw BizException.invalidParam("category_code 只能用小写字母、数字与下划线（2-64 位）");
        }
        return code;
    }

    private static String requireType(Object value) {
        if (!(value instanceof String raw) || !TYPES.contains(raw.trim())) {
            throw BizException.invalidParam(
                    "category_type 只能是 scene / craft / craft_sub / region / vessel");
        }
        return raw.trim();
    }

    private static String requireName(Object value) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("name 不能为空");
        }
        String name = raw.trim();
        if (name.length() > MAX_NAME) {
            throw BizException.invalidParam("name 不能超过 " + MAX_NAME + " 个字符");
        }
        return name;
    }

    private static String optionalString(Object value, int max, String field) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam(field + " 必须是字符串");
        }
        String text = raw.trim();
        if (text.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return text;
    }
}

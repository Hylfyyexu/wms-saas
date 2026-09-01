package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.Inventory;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 库存 Mapper
 *
 * <p><b>防超卖的核心 SQL 在这里。</b>库存扣减不用 BaseMapper 的 updateById，
 * 而是用一条<b>原子的 UPDATE</b>：
 * <pre>
 *   UPDATE inventory
 *   SET quantity = quantity - #{qty}, version = version + 1
 *   WHERE id = #{id} AND version = #{version} AND quantity >= #{qty}
 * </pre>
 *
 * <p>为什么这条 SQL 能防超卖：
 * <ul>
 *   <li>UPDATE 在 MySQL 是<b>行级原子操作</b>，并发时行会被锁住，串行执行。</li>
 *   <li><b>quantity &gt;= #{qty}</b> 条件保证"库存不够时更新不到"（返回 0 行），从源头杜绝超卖。</li>
 *   <li><b>version = #{version}</b> 乐观锁条件，防止"读了旧版本后覆盖别人已提交的修改"。</li>
 *   <li>返回影响行数：1=成功扣减；0=库存不足或版本冲突。</li>
 * </ul>
 *
 * <p>同理 freeze/unfreeze 只改 frozen_quantity，不碰 quantity（D-001）。
 */
@Mapper
public interface InventoryMapper extends BaseMapper<Inventory> {

    /**
     * 原子扣减在库数量（D-001 唯一入口）
     *
     * <p><b>防超卖原理：</b>这条 UPDATE 是<b>行级原子操作</b>，并发时 MySQL 行锁让
     * 扣减串行执行；<b>quantity &gt;= #{qty}</b> 条件保证库存不够时更新 0 行（不超卖）。
     * <b>不用 version 条件</b>——因为原子 UPDATE 本身就防超卖，加 version 反而会导致
     * 并发时误报"库存不足"（其实是版本冲突）。version 乐观锁更适合整行更新场景。
     *
     * @return 1=成功扣减；0=库存不足
     */
    @Update("UPDATE inventory SET quantity = quantity - #{qty}, version = version + 1 " +
            "WHERE id = #{id} AND quantity >= #{qty}")
    int deductStock(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 增加在库数量（入库/盘点盈）
     * 不需要 version 条件——增加永远不会超卖，只做行锁保护即可。
     *
     * @return 1=成功
     */
    @Update("UPDATE inventory SET quantity = quantity + #{qty}, version = version + 1 " +
            "WHERE id = #{id}")
    int addStock(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 冻结数量（拣货占用，D-001：拣货只改 frozen_quantity）
     * 冻结要校验"可用量足够"（quantity - frozen_quantity >= qty），防止超冻。
     *
     * @return 1=成功冻结；0=可用量不足
     */
    @Update("UPDATE inventory SET frozen_quantity = frozen_quantity + #{qty}, version = version + 1 " +
            "WHERE id = #{id} AND (quantity - frozen_quantity) >= #{qty}")
    int freezeStock(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 解冻数量（拣货取消/出库扣减时解冻）
     * 解冻要校验 frozen_quantity 足够。
     *
     * @return 1=成功解冻；0=frozen_quantity 不足
     */
    @Update("UPDATE inventory SET frozen_quantity = frozen_quantity - #{qty}, version = version + 1 " +
            "WHERE id = #{id} AND frozen_quantity >= #{qty}")
    int unfreezeStock(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 出库执行：扣在库 + 同步解冻（D-001 完整链路最后一步）
     * 条件：quantity >= qty（在库足够）且 frozen_quantity >= qty（冻结足够，代表已拣货）
     *
     * @return 1=成功；0=不满足条件
     */
    @Update("UPDATE inventory SET quantity = quantity - #{qty}, frozen_quantity = frozen_quantity - #{qty}, version = version + 1 " +
            "WHERE id = #{id} AND quantity >= #{qty} AND frozen_quantity >= #{qty}")
    int deductAndUnfreeze(@Param("id") Long id, @Param("qty") int qty);
}

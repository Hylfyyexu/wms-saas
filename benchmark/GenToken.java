import com.wms.security.JwtUtil;

/**
 * W4 压测辅助：用项目自己的 JwtUtil 生成一个真实 token。
 *
 * <p>为什么不手写 JWT 字符串：签名算法、claims 结构、密钥都必须与项目一致，
 * 手写极易出错（而且会让压测结果不可信）。直接复用生产代码最可靠。
 *
 * <p>用法：java GenToken [tenantId] [userId] [roleId]
 */
public class GenToken {
    public static void main(String[] args) {
        long tenantId = args.length > 0 ? Long.parseLong(args[0]) : 1001L;
        long userId = args.length > 1 ? Long.parseLong(args[1]) : 2003L;
        long roleId = args.length > 2 ? Long.parseLong(args[2]) : 1L;
        JwtUtil util = new JwtUtil();
        System.out.println(util.generateToken(userId, tenantId, roleId, "fruit_op1"));
    }
}

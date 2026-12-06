package co.yixiang.yshop.module.bar.enums;

/**
 * 资产类型字典。
 * 数量单位约定（与 sql/bar-schema.sql 文件头一致）：
 * BALANCE=分(元*100)；DRINK_CARD=0.1张(162.5张=1625)；TICKET/CHIP/FRAGMENT=个。
 */
public enum BarAssetType {

    /** 店内余额（分） */
    BALANCE,
    /** 酒卡（0.1张） */
    DRINK_CARD,
    /** 酒水券（个，按券种 item_id 区分） */
    TICKET,
    /** 游戏币/复活游戏币（个） */
    CHIP,
    /** 道具碎片（个） */
    FRAGMENT;

    /** 展示换算：余额转元，酒卡转张（1位小数），其余原样 */
    public String display(long qty) {
        return switch (this) {
            case BALANCE -> String.format("%.2f", qty / 100.0) + " 元";
            case DRINK_CARD -> stripZero(qty / 10.0) + " 张";
            default -> qty + " 个";
        };
    }

    private static String stripZero(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}

package co.yixiang.yshop.module.bar.enums;

import co.yixiang.yshop.framework.common.exception.ErrorCode;

/**
 * bar 模块错误码，占用 1_090_000_000 段
 */
public interface ErrorCodeConstants {

    ErrorCode ASSET_INSUFFICIENT = new ErrorCode(1_090_000_001, "资产余额不足");
    ErrorCode ASSET_NOT_FOUND = new ErrorCode(1_090_000_002, "资产账户不存在");
    ErrorCode ASSET_TYPE_INVALID = new ErrorCode(1_090_000_003, "不支持的资产类型");
    ErrorCode TICKET_NOT_FOUND = new ErrorCode(1_090_000_004, "券种不存在");
    ErrorCode STORED_WINE_NOT_FOUND = new ErrorCode(1_090_000_005, "存酒记录不存在");
    ErrorCode STORED_WINE_ALREADY_TAKEN = new ErrorCode(1_090_000_006, "存酒已被取走");
    ErrorCode SEASON_NOT_FOUND = new ErrorCode(1_090_000_101, "当前无进行中的赛季");
    ErrorCode SEASON_TIME_INVALID = new ErrorCode(1_090_000_102, "赛季时间不合法");
    ErrorCode RULE_NOT_FOUND = new ErrorCode(1_090_000_103, "赛制计分规则不存在");
    ErrorCode TOURNAMENT_NOT_FOUND = new ErrorCode(1_090_000_201, "赛事不存在");
    ErrorCode TOURNAMENT_STATUS_INVALID = new ErrorCode(1_090_000_202, "赛事状态不允许该操作");
    ErrorCode TOURNAMENT_SETTLE_EMPTY = new ErrorCode(1_090_000_203, "结算结果不能为空");
    ErrorCode TABLE_NOT_FOUND = new ErrorCode(1_090_000_301, "桌台不存在");
    ErrorCode SEAT_FULL = new ErrorCode(1_090_000_302, "该桌已无空座");
    ErrorCode QR_TOKEN_INVALID = new ErrorCode(1_090_000_303, "桌台二维码无效或已过期");
    ErrorCode QR_TOKEN_EXPIRED = new ErrorCode(1_090_000_304, "桌台二维码已过期，请重新扫码");
    ErrorCode SEAT_ALREADY_OCCUPIED = new ErrorCode(1_090_000_305, "请先离开当前座位");
    ErrorCode SEAT_NOT_FOUND = new ErrorCode(1_090_000_306, "有效座位不存在");
    ErrorCode TABLE_SEAT_RANGE_INVALID = new ErrorCode(1_090_000_308, "桌台座位配置超过9座范围，请核对历史座位记录");
    ErrorCode TABLE_DELETE_BLOCKED = new ErrorCode(1_090_000_315, "该桌有人入座或仍有进行中的局，请先清桌并结束对局后再删除");

    ErrorCode TICKET_REQUIRED = new ErrorCode(1_090_000_307, "请通过核销入场券入口入座");

    ErrorCode INVALID_ARGUMENT = new ErrorCode(1_090_000_400, "参数或业务关联不合法");
    ErrorCode SHOP_NOT_FOUND = new ErrorCode(1_090_000_401, "门店不存在或已停业");
    ErrorCode MEMBER_NOT_FOUND = new ErrorCode(1_090_000_402, "会员不存在或已停用");
    ErrorCode IDEMPOTENCY_CONFLICT = new ErrorCode(1_090_000_409, "重复请求的内容不一致");
    ErrorCode OUT_OF_ORDER = new ErrorCode(1_090_000_410, "请先结算更早的赛事；已结算历史不能插入计分");

    // 工作人员域（B2a）
    ErrorCode DEALER_DUTY_CONFLICT = new ErrorCode(1_090_000_501, "该桌已有在岗工作人员，或本人已在岗；换人请先离岗");
    ErrorCode DEALER_DUTY_NOT_FOUND = new ErrorCode(1_090_000_502, "无在岗记录");
    ErrorCode DEALER_NOT_ON_DUTY_TABLE = new ErrorCode(1_090_000_503, "本人未在该桌在岗");
    ErrorCode DEALER_NOT_BOUND = new ErrorCode(1_090_000_504, "未绑定工作人员或绑定已停用");
    ErrorCode DEALER_PERMISSION_DENIED = new ErrorCode(1_090_000_505, "员工账号缺少工作人员操作权限或不在门店白名单");
    ErrorCode DEALER_ROUND_EXISTS = new ErrorCode(1_090_000_506, "该桌已有进行中的局");
    ErrorCode DEALER_ROUND_PLAYER_NOT_FOUND = new ErrorCode(1_090_000_507, "该玩家不在本局或已下位");
    ErrorCode DEALER_FORMAT_NOT_FOUND = new ErrorCode(1_090_000_508, "默认赛制不存在，请先在工作台配置 ENTERTAINMENT 赛制");

    // 工作人员域（B2b：结算发奖/审批/绑定与赛制管理）
    ErrorCode DEALER_SETTLE_RANKS_INVALID = new ErrorCode(1_090_000_509, "名次提交不合法：需恰好 3 条且用户与名次互不重复");
    ErrorCode DEALER_SETTLE_PENDING_APPROVAL = new ErrorCode(1_090_000_510, "工作人员本人出现在名次中，已提交店长审批，请等待处理");
    ErrorCode DEALER_SETTLE_DRAFT_NOT_FOUND = new ErrorCode(1_090_000_511, "该局无待审批的结算草稿");
    ErrorCode DEALER_REWARD_RULE_INVALID = new ErrorCode(1_090_000_512, "奖励规则配置不合法（资产类型/券种/数量）");
    ErrorCode DEALER_BINDING_INVALID = new ErrorCode(1_090_000_513, "员工绑定参数不合法（角色类型或员工账号状态）");
    ErrorCode DEALER_SETTLE_REVISION_CONFLICT = new ErrorCode(1_090_000_514, "结算草稿已变化，请刷新后重试");

    // 桌位小程序码（批次 2）
    ErrorCode WXACODE_NOT_CONFIGURED = new ErrorCode(1_090_000_601, "小程序码生成未配置");
    ErrorCode WXACODE_GENERATE_FAILED = new ErrorCode(1_090_000_602, "小程序码生成失败");

    // ========== 盲注时钟云同步（clock 700 段） ==========
    ErrorCode CLOCK_TEMPLATE_NOT_FOUND = new ErrorCode(1_090_000_701, "盲注模板不存在");
    ErrorCode CLOCK_TEMPLATE_INVALID = new ErrorCode(1_090_000_702, "盲注模板配置不合法：级别 1-60 级、小盲须小于大盲（休息级除外）、时长 60-3599 秒");
    ErrorCode CLOCK_TEMPLATE_CODE_EXISTS = new ErrorCode(1_090_000_703, "模板编码已存在");
    ErrorCode CLOCK_TEMPLATE_IN_USE = new ErrorCode(1_090_000_704, "该模板正被进行中的场次使用，不能删除");
    ErrorCode CLOCK_PAIR_CODE_INVALID = new ErrorCode(1_090_000_705, "配对码无效或已过期");
    ErrorCode CLOCK_DEVICE_NOT_FOUND = new ErrorCode(1_090_000_706, "设备不存在或未绑定");
    ErrorCode CLOCK_DEVICE_TABLE_TAKEN = new ErrorCode(1_090_000_707, "该台号已绑定其他设备");
    ErrorCode CLOCK_SESSION_ACTIVE_EXISTS = new ErrorCode(1_090_000_708, "该设备已有进行中的场次");
    ErrorCode CLOCK_SESSION_NOT_FOUND = new ErrorCode(1_090_000_709, "场次不存在或已结束");
    ErrorCode CLOCK_SESSION_SEQ_STALE = new ErrorCode(1_090_000_710, "上报序号落后，已忽略");
    ErrorCode CLOCK_TOKEN_INVALID = new ErrorCode(1_090_000_711, "设备令牌无效，请重新配对");
}

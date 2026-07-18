package com.szyh.ic.bankbranch.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@TableName(value = "bank_branch")
@Schema(description = "银行网点信息")
public class BankBranch {

    @TableId(value = "id", type = IdType.INPUT)
    @Schema(description = "主键ID")
    private Long id;

    @TableField("bank_code")
    @Schema(description = "银行编码")
    private String bankCode;

    @TableField("bank_name")
    @Schema(description = "银行名称")
    private String bankName;

    @TableField("branch_name")
    @Schema(description = "网点名称")
    private String branchName;

    @TableField("province")
    @Schema(description = "省份")
    private String province;

    @TableField("city")
    @Schema(description = "城市")
    private String city;

    @TableField("address")
    @Schema(description = "详细地址")
    private String address;

    @TableField("status")
    @Schema(description = "状态")
    private String status;

    @TableField("branch_name_pinyin")
    @Schema(description = "网点名称全拼")
    private String branchNamePinyin;

    @TableField("branch_name_pinyin_short")
    @Schema(description = "网点名称拼音首字母")
    private String branchNamePinyinShort;
}

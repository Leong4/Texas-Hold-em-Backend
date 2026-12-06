import type { CrudSchema } from '@/hooks/web/useCrudSchemas'
import { dateFormatter } from '@/utils/formatTime'
import { TableColumn } from '@/types/table'
import * as MailAccountApi from '@/api/system/mail/account'
import type { Ref } from 'vue'

type MailAccountOption = Pick<MailAccountApi.MailAccountVO, 'id' | 'mail'>

// 表单校验
export const rules = reactive({
  name: [required],
  code: [required],
  accountId: [required],
  label: [required],
  content: [required],
  params: [required],
  status: [required]
})

const createCrudSchemas = (
  accountList: Ref<MailAccountOption[]>,
  loadAccounts: () => Promise<MailAccountOption[]>
): CrudSchema[] => [
  {
    label: '模板编码',
    field: 'code',
    isSearch: true
  },
  {
    label: '模板名称',
    field: 'name',
    isSearch: true
  },
  {
    label: '模板标题',
    field: 'title'
  },
  {
    label: '模板内容',
    field: 'content',
    form: {
      component: 'Editor',
      componentProps: {
        valueHtml: '',
        height: 200
      }
    }
  },
  {
    label: '邮箱账号',
    field: 'accountId',
    width: '200px',
    formatter: (_: Recordable, __: TableColumn, cellValue: number) => {
      return accountList.value.find((account) => account.id === cellValue)?.mail
    },
    search: {
      show: true,
      component: 'Select',
      api: loadAccounts,
      componentProps: {
        optionsAlias: {
          labelField: 'mail',
          valueField: 'id'
        }
      }
    },
    form: {
      component: 'Select',
      api: loadAccounts,
      componentProps: {
        optionsAlias: {
          labelField: 'mail',
          valueField: 'id'
        }
      }
    }
  },
  {
    label: '发送人名称',
    field: 'nickname'
  },
  {
    label: '开启状态',
    field: 'status',
    isSearch: true,
    dictType: DICT_TYPE.COMMON_STATUS,
    dictClass: 'number'
  },
  {
    label: '备注',
    field: 'remark',
    isTable: false
  },
  {
    label: '创建时间',
    field: 'createTime',
    isForm: false,
    formatter: dateFormatter,
    search: {
      show: true,
      component: 'DatePicker',
      componentProps: {
        valueFormat: 'YYYY-MM-DD HH:mm:ss',
        type: 'daterange',
        defaultTime: [new Date('1 00:00:00'), new Date('1 23:59:59')]
      }
    }
  },
  {
    label: '操作',
    field: 'action',
    isForm: false
  }
]

export const useMailTemplateSchemas = () => {
  const accountList = ref<MailAccountOption[]>([])
  let request: Promise<MailAccountOption[]> | undefined
  const loadAccounts = () => {
    // 搜索和编辑表单共用本次页面初始化的请求。
    request ??= MailAccountApi.getSimpleMailAccountList()
      .then((accounts: MailAccountOption[]) => {
        accountList.value = accounts
        return accounts
      })
      .catch(() => [])
      .finally(() => {
        request = undefined
      })
    return request
  }
  return useCrudSchemas(createCrudSchemas(accountList, loadAccounts))
}

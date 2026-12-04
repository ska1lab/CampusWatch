export const title = "派发确认的执行条件"

const actionLabels = {
  ChangeBasis: "关键依据或对象发生变化",
  RefreshDraft: "重新核对并修订",
  EditSelection: "重新勾选任务",
  Confirm: "管理员确认",
  LoseScope: "管理员授权撤销",
  LoseAssignee: "负责人资格失效",
  Execute: "全部派发并记回执",
  Rejected: "拒绝本次执行",
  Replay: "返回已有回执",
}

export function state(vars) {
  if (vars.writes === 1) return "已派发并留存回执"
  if (!vars.authorized) return "权限失效"
  if (vars.draftVersion !== vars.version) return "依据变化待复核"

  const signedItems = vars.signed.items
  const sameSelection = signedItems.length === vars.selection.length
    && vars.selection.every(item => signedItems.includes(item))
  if (vars.signed.rev !== vars.version || !sameSelection) return "草案待确认"
  if (!vars.selection.every(item => vars.qualified.includes(item))) return "所选负责人失去资格"
  return "已确认待执行"
}

export const step = action => actionLabels[action] ?? action

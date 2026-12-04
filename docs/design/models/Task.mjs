export const title = "一项协同任务的生命周期"

const stateLabels = {
  ABSENT: "尚未派发",
  ASSIGNED: "已派发",
  IN_PROGRESS: "执行中",
  SUBMITTED: "待验收",
  ACCEPTED: "验收通过",
  CANCELLED: "已撤销",
}

const actionLabels = {
  Dispatch: "管理员确认派发",
  Progress: "负责人反馈进度",
  Submit: "负责人提交结果",
  ReturnFeedback: "管理员退回补充",
  AcceptTask: "管理员验收通过",
  Reassign: "管理员确认改派",
  CancelUnneeded: "管理员说明理由并撤销",
}

export const state = vars => stateLabels[vars.state[1]]

export function step(action, from) {
  if (action === "CancelAndReplace") {
    return from.state[1] === "ABSENT" ? "确认派发接替任务" : "撤销并派发接替任务"
  }
  return actionLabels[action] ?? action
}

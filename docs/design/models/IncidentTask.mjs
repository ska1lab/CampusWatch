export const title = "事件从受理到结案"

const phaseLabels = {
  ACCEPTED: "已受理",
  IN_PROGRESS: "处置中",
  CLOSED: "已结案",
}

const actionLabels = {
  Dispatch: "管理员首次正式派发",
  CloseZero: "管理员核实并确认零任务结案",
  CloseHandled: "管理员审核任务及结论后结案",
  Done: "结束",
}

export const state = ({ phase }) => phaseLabels[phase]
export const step = action => actionLabels[action] ?? action

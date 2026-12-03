'use client'

import { Label } from '@/components/ui/label'

interface DebuggerModeSwitchProps {
  id?: string
  checked: boolean
  onToggle: (nextChecked: boolean) => void
}

/**
 * 通用「仅扫描岗位不投递（调试模式）」开关组件，供各平台配置页复用。
 */
export default function DebuggerModeSwitch({
  id = 'debuggerMode',
  checked,
  onToggle,
}: DebuggerModeSwitchProps) {
  return (
    <div className="flex flex-col gap-4 rounded-lg border bg-muted/20 p-4 sm:flex-row sm:items-center sm:justify-between">
      <div className="space-y-1">
        <Label htmlFor={id} className="text-base font-medium">
          仅扫描岗位不投递（调试模式）
        </Label>
        <p className="text-sm text-muted-foreground">
          开启后仅按筛选条件遍历搜索岗位并保存详情到“投递分析”，不会向 HR 发送消息或投递简历。修改后请点击“保存配置”或直接点击开始按钮生效。
        </p>
      </div>
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label="仅扫描岗位不投递（调试模式）"
        onClick={() => onToggle(!checked)}
        className={`relative inline-flex h-7 w-12 shrink-0 cursor-pointer items-center rounded-full border-2 border-transparent transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 ${
          checked ? 'bg-primary' : 'bg-muted-foreground/40'
        }`}
      >
        <span
          aria-hidden="true"
          className={`pointer-events-none block h-5 w-5 rounded-full bg-background shadow-lg ring-0 transition-transform ${
            checked ? 'translate-x-5' : 'translate-x-0.5'
          }`}
        />
      </button>
    </div>
  )
}

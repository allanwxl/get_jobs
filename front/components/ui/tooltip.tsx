"use client"

import * as React from "react"
import { createPortal } from "react-dom"

type TooltipProps = {
  content?: string | null
  title?: string
  children: React.ReactNode
  className?: string
}

/**
 * 基于 Portal 的悬浮提示组件，避免被表格 overflow-x-auto 或 sticky 列裁剪。
 * 支持长文本滚动阅读与自动上下翻转定位。
 */
export function Tooltip({ content, title, children, className }: TooltipProps) {
  const triggerRef = React.useRef<HTMLDivElement | null>(null)
  const tooltipRef = React.useRef<HTMLDivElement | null>(null)
  const closeTimerRef = React.useRef<number | null>(null)

  const [open, setOpen] = React.useState(false)
  const [mounted, setMounted] = React.useState(false)
  const [position, setPosition] = React.useState<{
    left: number
    top?: number
    bottom?: number
    maxWidth: number
  }>({ left: 12, top: 0, maxWidth: 448 })

  const trimmedContent = content?.trim() || ""
  const hasContent = trimmedContent.length > 0 && trimmedContent !== "-"

  React.useEffect(() => {
    setMounted(true)
    return () => {
      if (closeTimerRef.current !== null) {
        window.clearTimeout(closeTimerRef.current)
      }
    }
  }, [])

  const clearCloseTimer = React.useCallback(() => {
    if (closeTimerRef.current !== null) {
      window.clearTimeout(closeTimerRef.current)
      closeTimerRef.current = null
    }
  }, [])

  const updatePosition = React.useCallback(() => {
    const el = triggerRef.current
    if (!el || typeof window === "undefined") return
    const rect = el.getBoundingClientRect()
    const viewportW = window.innerWidth
    const viewportH = window.innerHeight
    const margin = 12
    const maxWidth = Math.min(448, viewportW - margin * 2)
    const left = Math.max(margin, Math.min(rect.left, viewportW - maxWidth - margin))
    const spaceBelow = viewportH - rect.bottom
    const openAbove = spaceBelow < 240 && rect.top > spaceBelow

    if (openAbove) {
      setPosition({
        left,
        bottom: viewportH - rect.top + 8,
        maxWidth,
      })
    } else {
      setPosition({
        left,
        top: rect.bottom + 8,
        maxWidth,
      })
    }
  }, [])

  const handleOpen = React.useCallback(() => {
    if (!hasContent) return
    clearCloseTimer()
    updatePosition()
    setOpen(true)
  }, [clearCloseTimer, hasContent, updatePosition])

  const handleScheduleClose = React.useCallback(() => {
    clearCloseTimer()
    closeTimerRef.current = window.setTimeout(() => {
      setOpen(false)
    }, 120)
  }, [clearCloseTimer])

  React.useEffect(() => {
    if (!open) return
    const handleScroll = (event: Event) => {
      if (tooltipRef.current && event.target instanceof Node && tooltipRef.current.contains(event.target)) {
        return
      }
      setOpen(false)
    }
    const handleResize = () => updatePosition()
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(false)
    }
    window.addEventListener("scroll", handleScroll, true)
    window.addEventListener("resize", handleResize)
    window.addEventListener("keydown", handleKeyDown)
    return () => {
      window.removeEventListener("scroll", handleScroll, true)
      window.removeEventListener("resize", handleResize)
      window.removeEventListener("keydown", handleKeyDown)
    }
  }, [open, updatePosition])

  return (
    <div
      ref={triggerRef}
      className={className}
      onMouseEnter={handleOpen}
      onMouseLeave={handleScheduleClose}
      onFocus={handleOpen}
      onBlur={handleScheduleClose}
    >
      {children}
      {mounted && open && hasContent
        ? createPortal(
            <div
              ref={tooltipRef}
              role="tooltip"
              onMouseEnter={clearCloseTimer}
              onMouseLeave={handleScheduleClose}
              style={{
                left: `${position.left}px`,
                top: position.top !== undefined ? `${position.top}px` : undefined,
                bottom: position.bottom !== undefined ? `${position.bottom}px` : undefined,
                width: `${position.maxWidth}px`,
              }}
              className="fixed z-[60] rounded-xl border border-gray-200 dark:border-neutral-700 bg-white dark:bg-neutral-900 p-3 text-xs leading-5 text-gray-800 dark:text-gray-100 shadow-2xl"
            >
              {title && (
                <div className="mb-1.5 flex items-center justify-between border-b border-gray-100 dark:border-neutral-800 pb-1 text-[11px] font-semibold text-gray-500 dark:text-gray-400">
                  <span>{title}</span>
                  <span className="font-normal">点击单元格可打开全文</span>
                </div>
              )}
              <div className="max-h-72 overflow-y-auto whitespace-pre-wrap break-words pr-1">
                {content}
              </div>
            </div>,
            document.body
          )
        : null}
    </div>
  )
}

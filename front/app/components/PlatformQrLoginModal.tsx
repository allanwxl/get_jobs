'use client'

import { useState, useEffect, useRef, useCallback } from 'react'
import { BiQrScan, BiRefresh, BiX } from 'react-icons/bi'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { API_BASE } from '@/lib/api'

interface PlatformQrLoginModalProps {
  open: boolean
  onClose: () => void
  platformName: string
  qrEndpoint: string
  scanHint?: string
  isLoggedIn: boolean
  onLoggedInDetected?: () => void
}

/**
 * 通用平台网页扫码登录弹窗：拉取后端 Playwright 登录二维码并轮询刷新，登录后自动关闭。
 */
export default function PlatformQrLoginModal({
  open,
  onClose,
  platformName,
  qrEndpoint,
  scanHint,
  isLoggedIn,
  onLoggedInDetected,
}: PlatformQrLoginModalProps) {
  const [qrLoading, setQrLoading] = useState(false)
  const [qrImage, setQrImage] = useState<string | null>(null)
  const [qrError, setQrError] = useState<string | null>(null)
  const fetchingRef = useRef(false)

  const fetchQrCode = useCallback(async (refresh = false) => {
    if (fetchingRef.current) return
    fetchingRef.current = true
    try {
      setQrLoading(true)
      setQrError(null)
      const response = await fetch(`${API_BASE}${qrEndpoint}?refresh=${refresh}`)
      const data = await response.json()
      if (data.loggedIn) {
        onLoggedInDetected?.()
        onClose()
        return
      }
      if (data.success && data.imageBase64) {
        setQrImage(data.imageBase64)
      } else {
        setQrError(data.message || `未能获取到 ${platformName} 登录二维码`)
      }
    } catch (error) {
      console.error(`Failed to fetch ${platformName} QR code:`, error)
      setQrError(`无法连接后端服务（${API_BASE}），请确认服务已启动`)
    } finally {
      fetchingRef.current = false
      setQrLoading(false)
    }
  }, [qrEndpoint, platformName, onLoggedInDetected, onClose])

  useEffect(() => {
    if (!open) {
      setQrImage(null)
      setQrError(null)
      return
    }
    fetchQrCode(true)
  }, [open, fetchQrCode])

  useEffect(() => {
    if (isLoggedIn && open) {
      onClose()
    }
  }, [isLoggedIn, open, onClose])

  useEffect(() => {
    if (!open || isLoggedIn) return
    const timer = window.setInterval(() => {
      fetchQrCode(false)
    }, 4000)
    return () => window.clearInterval(timer)
  }, [open, isLoggedIn, fetchQrCode])

  if (!open) return null

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4" role="dialog" aria-modal="true">
      <div className="bg-white dark:bg-neutral-900 rounded-2xl shadow-2xl w-full max-w-md border border-gray-200 dark:border-neutral-800 animate-in fade-in zoom-in-95">
        <Card className="border-0">
          <CardHeader className="pb-2">
            <CardTitle className="text-lg flex items-center justify-between gap-2">
              <span className="flex items-center gap-2">
                <BiQrScan className="text-teal-500" />
                {platformName}扫码登录
              </span>
              <button
                type="button"
                onClick={onClose}
                className="rounded-full p-1 text-muted-foreground hover:bg-muted hover:text-foreground"
                aria-label="关闭"
              >
                <BiX className="text-xl" />
              </button>
            </CardTitle>
            <CardDescription>
              {scanHint || `请使用 ${platformName} APP 或微信扫描下方二维码，确认登录后弹窗会自动关闭`}
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className="flex min-h-[260px] items-center justify-center rounded-xl border bg-muted/20 p-4">
              {qrImage ? (
                <img
                  src={qrImage}
                  alt={`${platformName}登录二维码`}
                  className="max-h-[340px] w-auto rounded-lg border bg-white p-2 object-contain shadow-sm"
                />
              ) : qrLoading ? (
                <p className="text-sm text-muted-foreground">正在加载二维码，请稍候...</p>
              ) : (
                <p className="text-sm text-red-500 text-center">{qrError || '未能加载二维码'}</p>
              )}
            </div>
            {qrError && qrImage && (
              <p className="text-xs text-red-500 text-center">{qrError}</p>
            )}
            <div className="flex justify-end gap-2">
              <Button
                type="button"
                variant="outline"
                disabled={qrLoading}
                onClick={() => fetchQrCode(true)}
                className="rounded-full px-4"
              >
                <BiRefresh className={`mr-1 ${qrLoading ? 'animate-spin' : ''}`} />
                {qrLoading ? '刷新中...' : '刷新二维码'}
              </Button>
              <Button
                type="button"
                variant="ghost"
                onClick={onClose}
                className="rounded-full px-4"
              >
                关闭
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  )
}

//go:build ignore

// 生成 icon.ico：品牌图标（蓝色渐变圆角方块 + 白色六角 mesh 节点），多尺寸 16/32/48/256。
// 运行：go run genicon.go   → 覆盖 icon.ico。
// 之后需重新生成资源：rsrc -ico icon.ico -o rsrc_windows_amd64.syso
package main

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"math"
	"os"
)

var (
	cTop  = color.RGBA{56, 189, 248, 255}  // #38BDF8 亮蓝
	cMid  = color.RGBA{59, 130, 246, 255}  // #3B82F6 品牌蓝
	cBot  = color.RGBA{79, 70, 229, 255}   // #4F46E5 靛蓝
	white = color.RGBA{255, 255, 255, 255}
	none  = color.RGBA{0, 0, 0, 0}
)

func main() {
	sizes := []int{16, 32, 48, 256}
	icons := map[int][]byte{}
	for _, s := range sizes {
		icons[s] = render(s)
	}
	if err := os.WriteFile("icon.ico", buildICO(icons), 0644); err != nil {
		panic(err)
	}
	println("icon.ico written")
}

// drawGlyph 绘制品牌标记：白色盾牌剪影（外层白盾 + 内层渐变底盾挖腔）+ 腔内「●—●」连接符号。
// 采用「盾牌+link」设计：单一粗壮闭合轮廓，16px 托盘下仍清晰；盾=安全(VPN)、link=连通。
// 2026-12-07 迭代：略细轮廓与节点/连接条，腔体略放大，缓解「有点满」。
func drawGlyph(img *image.RGBA, size int) {
	u := unit(size)
	cx := float64(size) / 2
	small := size < 48

	// 盾牌 y 值/半宽按百分比描述；腔体略放大（top 更低、body 更高、halfW 略宽），呼吸更足
	top, body, tip, halfW := 11*u, 70*u, 90*u, 32*u
	thick := 8 * u
	if small {
		top, body, tip, halfW = 12*u, 69*u, 90*u, 33*u
		thick = 10 * u
	}

	// 外层：实心白盾
	outer := shieldShape(cx, top, halfW, body, tip)
	fillPolygon(img, outer, white)

	// 内层：按厚度内缩的盾形，用真实渐变底色回填，形成均匀的白色盾牌轮廓 + 挖出的腔体
	inner := shieldShape(cx, top+thick, halfW-thick, body-thick, tip-thick)
	fillPolygonGradient(img, inner, size)

	// 腔内连接符号：两个圆点 + 中间横杠，垂直居中于腔体（略偏下，视觉更稳）。
	// 大尺寸略细、小尺寸保持粗壮，避免 16px 糊。
	nodeR := 6 * u
	lineT := 4 * u
	if small {
		nodeR = 7.5 * u
		lineT = 5 * u
	}
	cavTop := top + thick
	cavBody := body - thick
	ly := cavTop + (cavBody-cavTop)*0.55
	linkHalf := 11 * u
	fillCircle(img, cx-linkHalf, ly, nodeR, white)
	fillCircle(img, cx+linkHalf, ly, nodeR, white)
	drawLine(img, cx-linkHalf+nodeR*0.8, ly, cx+linkHalf-nodeR*0.8, ly, lineT)
}

type pt struct{ x, y float64 }

// shieldShape 返回盾牌顶点（顺时针，从左上开始）：
// 上肩带切角 -> 直边 -> 收腰到底尖，Fluent 扁平风格。
func shieldShape(cx, top, halfW, body, tip float64) []pt {
	corner := halfW * 0.28 // 上肩切角水平内收量
	l, r := cx-halfW, cx+halfW
	return []pt{
		{x: l + corner, y: top},
		{x: r - corner, y: top},
		{x: r, y: top + corner},
		{x: r, y: body},
		{x: cx, y: tip},
		{x: l, y: body},
		{x: l, y: top + corner},
	}
}

// fillPolygon 用扫描线 + 4x4 超采样把多边形填成实色（背景恒不透明，直接覆盖）。
func fillPolygon(img *image.RGBA, pts []pt, c color.RGBA) {
	minY, maxY := pts[0].y, pts[0].y
	for _, p := range pts {
		minY = math.Min(minY, p.y)
		maxY = math.Max(maxY, p.y)
	}
	const SS = 4
	b := img.Bounds()
	for py := int(math.Floor(minY)); py <= int(math.Ceil(maxY)); py++ {
		for px := 0; px < img.Rect.Dx(); px++ {
			if px < b.Min.X || py < b.Min.Y || py >= b.Max.Y {
				continue
			}
			hit := 0
			for sy := 0; sy < SS; sy++ {
				fy := float64(py) + (float64(sy)+0.5)/SS
				for sx := 0; sx < SS; sx++ {
					fx := float64(px) + (float64(sx)+0.5)/SS
					if pointInPoly(fx, fy, pts) {
						hit++
					}
				}
			}
			if hit == 0 {
				continue
			}
			// 按覆盖度把目标色叠到现有底色上（底色不透明）
			a := float64(hit) / (SS * SS)
			img.Set(px, py, blendColor(img.At(px, py), c, a))
		}
	}
}

// fillPolygonGradient 用扫描线 + 超采样把多边形填成磁贴渐变底色（按像素所在行取色），
// 用于盾牌内腔回填，使其与磁贴竖向渐变无缝衔接。
func fillPolygonGradient(img *image.RGBA, pts []pt, size int) {
	minY, maxY := pts[0].y, pts[0].y
	for _, p := range pts {
		minY = math.Min(minY, p.y)
		maxY = math.Max(maxY, p.y)
	}
	const SS = 4
	b := img.Bounds()
	for py := int(math.Floor(minY)); py <= int(math.Ceil(maxY)); py++ {
		rowCol := gradColor(float64(py) / float64(size-1))
		for px := 0; px < img.Rect.Dx(); px++ {
			if px < b.Min.X || py < b.Min.Y || py >= b.Max.Y {
				continue
			}
			hit := 0
			for sy := 0; sy < SS; sy++ {
				fy := float64(py) + (float64(sy)+0.5)/SS
				for sx := 0; sx < SS; sx++ {
					fx := float64(px) + (float64(sx)+0.5)/SS
					if pointInPoly(fx, fy, pts) {
						hit++
					}
				}
			}
			if hit == 0 {
				continue
			}
			a := float64(hit) / (SS * SS)
			img.Set(px, py, blendColor(img.At(px, py), rowCol, a))
		}
	}
}

func pointInPoly(x, y float64, pts []pt) bool {
	inside := false
	j := len(pts) - 1
	for i := 0; i < len(pts); i++ {
		xi, yi := pts[i].x, pts[i].y
		xj, yj := pts[j].x, pts[j].y
		if (yi > y) != (yj > y) && x < (xj-xi)*(y-yi)/(yj-yi)+xi {
			inside = !inside
		}
		j = i
	}
	return inside
}

// blendColor 把不透明目标色按覆盖度 alpha 叠到底色上。
func blendColor(dst color.Color, c color.RGBA, alpha float64) color.RGBA {
	dr, dg, db, _ := dst.RGBA()
	mix := func(dc uint32, sc uint8) uint8 {
		v := alpha*float64(sc) + (1-alpha)*float64(dc)/257.0
		if v > 255 {
			v = 255
		}
		return uint8(math.Round(v))
	}
	return color.RGBA{mix(dr, c.R), mix(dg, c.G), mix(db, c.B), 255}
}

// unit：按图标边长归一化的比例尺（返回 size/100，便于用「百分比」思考布局）。
func unit(size int) float64 { return float64(size) / 100.0 }

func render(size int) []byte {
	img := image.NewRGBA(image.Rect(0, 0, size, size))
	// 圆角方块底（渐变）
	radius := float64(size) * 0.23
	for y := 0; y < size; y++ {
		t := float64(y) / float64(size-1)
		row := lerp(cTop, cMid, cBot, t)
		for x := 0; x < size; x++ {
			a := rrCoverage(x, y, size, radius)
			if a <= 0 {
				continue
			}
			row.A = uint8(math.Round(255 * a))
			img.Set(x, y, row)
		}
	}

	// 核心标记：3 个节点排成三角形（mesh 的极简剪影）。
	// 小尺寸(<48px)只画 3 个粗壮圆点、彼此留足空隙 -> 16px 托盘也清晰不糊；
	// 大尺寸(>=48px)再用粗杠把三点连成三角形，呈「连接」含义。
	drawGlyph(img, size)

	var buf bytes.Buffer
	if err := png.Encode(&buf, img); err != nil {
		panic(err)
	}
	return buf.Bytes()
}

// ---- 几何/绘制 ----

func gradColor(t float64) color.RGBA {
	if t < 0.5 {
		return lerp2(cTop, cMid, t*2)
	}
	return lerp2(cMid, cBot, (t-0.5)*2)
}

func lerp(cTop, cMid, cBot color.RGBA, t float64) color.RGBA {
	if t < 0.5 {
		return lerp2(cTop, cMid, t*2)
	}
	return lerp2(cMid, cBot, (t-0.5)*2)
}

func lerp2(a, b color.RGBA, t float64) color.RGBA {
	if t < 0 {
		t = 0
	}
	if t > 1 {
		t = 1
	}
	return color.RGBA{
		R: uint8(math.Round(float64(a.R) + (float64(b.R)-float64(a.R))*t)),
		G: uint8(math.Round(float64(a.G) + (float64(b.G)-float64(a.G))*t)),
		B: uint8(math.Round(float64(a.B) + (float64(b.B)-float64(a.B))*t)),
		A: 255,
	}
}

func rrCoverage(px, py, size int, radius float64) float64 {
	const SS = 4
	hit := 0
	for sy := 0; sy < SS; sy++ {
		for sx := 0; sx < SS; sx++ {
			fx := float64(px) + (float64(sx)+0.5)/SS
			fy := float64(py) + (float64(sy)+0.5)/SS
			if inRoundRect(fx, fy, size, radius) {
				hit++
			}
		}
	}
	return float64(hit) / (SS * SS)
}

func inRoundRect(fx, fy float64, size int, radius float64) bool {
	if fx < 0 || fy < 0 || fx > float64(size) || fy > float64(size) {
		return false
	}
	cx := clamp(fx, radius, float64(size)-radius)
	cy := clamp(fy, radius, float64(size)-radius)
	dx, dy := fx-cx, fy-cy
	return dx*dx+dy*dy <= radius*radius
}

func clamp(v, lo, hi float64) float64 {
	if v < lo {
		return lo
	}
	if v > hi {
		return hi
	}
	return v
}

func fillCircle(img *image.RGBA, cx, cy, r float64, c color.RGBA) {
	b := img.Bounds()
	for y := int(math.Floor(cy - r - 1)); y <= int(math.Ceil(cy + r + 1)); y++ {
		for x := int(math.Floor(cx - r - 1)); x <= int(math.Ceil(cx + r + 1)); x++ {
			if x < b.Min.X || x >= b.Max.X || y < b.Min.Y || y >= b.Max.Y {
				continue
			}
			a := circleCoverage(x, y, cx, cy, r)
			if a <= 0 {
				continue
			}
			dst := img.At(x, y)
			_, _, _, da := dst.RGBA()
			if da == 0 {
				// 直通 alpha：透明底上按覆盖度存「黑 RGB + alpha」，
				// 避免半透明边缘像素带出彩色 fringe。
				img.Set(x, y, color.RGBA{0, 0, 0, uint8(math.Round(255 * a))})
			} else {
				img.Set(x, y, blendWhite(dst, a))
			}
		}
	}
}

func circleCoverage(px, py int, cx, cy, r float64) float64 {
	const SS = 4
	hit := 0
	for sy := 0; sy < SS; sy++ {
		for sx := 0; sx < SS; sx++ {
			fx := float64(px) + (float64(sx)+0.5)/SS
			fy := float64(py) + (float64(sy)+0.5)/SS
			dx, dy := fx-cx, fy-cy
			if dx*dx+dy*dy <= r*r {
				hit++
			}
		}
	}
	return float64(hit) / (SS * SS)
}

// blendWhite 把不透明白色按覆盖度 alpha 叠到底色上（背景恒不透明）。
func blendWhite(dst color.Color, alpha float64) color.RGBA {
	dr, dg, db, _ := dst.RGBA()
	mix := func(dc uint32) uint8 {
		v := alpha*255 + (1-alpha)*float64(dc)/257.0
		if v > 255 {
			v = 255
		}
		return uint8(math.Round(v))
	}
	return color.RGBA{mix(dr), mix(dg), mix(db), 255}
}

func drawLine(img *image.RGBA, x0, y0, x1, y1, thickness float64) {
	length := math.Hypot(x1-x0, y1-y0)
	if length == 0 {
		return
	}
	steps := int(length * 3)
	for i := 0; i <= steps; i++ {
		t := float64(i) / float64(steps)
		fillCircle(img, x0+(x1-x0)*t, y0+(y1-y0)*t, thickness/2, white)
	}
}

// ---- ICO 容器：BMP(16/32/48) + PNG(256) ----

type icoEntry struct {
	w, h   int
	data   []byte
	isPNG  bool
	offset uint32
}

func buildICO(icons map[int][]byte) []byte {
	var entries []icoEntry
	for _, s := range []int{16, 32, 48, 256} {
		data := icons[s]
		if s == 256 {
			entries = append(entries, icoEntry{w: 256, h: 256, data: data, isPNG: true})
		} else {
			entries = append(entries, icoEntry{w: s, h: s, data: pngBytesToBMPDIB(data, s), isPNG: false})
		}
	}
	headerSize := 6 + 16*len(entries)
	var out bytes.Buffer
	binary.Write(&out, binary.LittleEndian, uint16(0))
	binary.Write(&out, binary.LittleEndian, uint16(1))
	binary.Write(&out, binary.LittleEndian, uint16(len(entries)))
	offset := uint32(headerSize)
	for _, e := range entries {
		var wb, hb byte
		if e.w == 256 {
			wb, hb = 0, 0
		} else {
			wb, hb = byte(e.w), byte(e.h)
		}
		out.WriteByte(wb)
		out.WriteByte(hb)
		out.WriteByte(0)
		out.WriteByte(0)
		binary.Write(&out, binary.LittleEndian, uint16(1))
		binary.Write(&out, binary.LittleEndian, uint16(32))
		binary.Write(&out, binary.LittleEndian, uint32(len(e.data)))
		binary.Write(&out, binary.LittleEndian, offset)
		offset += uint32(len(e.data))
	}
	for _, e := range entries {
		out.Write(e.data)
	}
	return out.Bytes()
}

func pngBytesToBMPDIB(pngBytes []byte, size int) []byte {
	img, err := png.Decode(bytes.NewReader(pngBytes))
	if err != nil {
		panic(err)
	}
	w, h := size, size
	stride := 4 * w
	var dib bytes.Buffer
	binary.Write(&dib, binary.LittleEndian, uint32(40))
	binary.Write(&dib, binary.LittleEndian, int32(w))
	binary.Write(&dib, binary.LittleEndian, int32(2*h))
	binary.Write(&dib, binary.LittleEndian, uint16(1))
	binary.Write(&dib, binary.LittleEndian, uint16(32))
	binary.Write(&dib, binary.LittleEndian, uint32(0))
	binary.Write(&dib, binary.LittleEndian, uint32(stride*h*2))
	binary.Write(&dib, binary.LittleEndian, int32(0))
	binary.Write(&dib, binary.LittleEndian, int32(0))
	binary.Write(&dib, binary.LittleEndian, uint32(0))
	binary.Write(&dib, binary.LittleEndian, uint32(0))
	for y := h - 1; y >= 0; y-- {
		for x := 0; x < w; x++ {
			r, g, b, a := img.At(x, y).RGBA()
			dib.WriteByte(byte(b >> 8))
			dib.WriteByte(byte(g >> 8))
			dib.WriteByte(byte(r >> 8))
			dib.WriteByte(byte(a >> 8))
		}
	}
	maskStride := ((w + 31) / 32) * 4
	for y := h - 1; y >= 0; y-- {
		row := make([]byte, maskStride)
		for x := 0; x < w; x++ {
			_, _, _, a := img.At(x, y).RGBA()
			if a == 0 {
				row[x/8] |= 0x80 >> (x % 8)
			}
		}
		dib.Write(row)
	}
	return dib.Bytes()
}

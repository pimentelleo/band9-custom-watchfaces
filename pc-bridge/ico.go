package main

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"math"
	"os"
	"path/filepath"
)

// BuildAppIconICO generates a crisp multi-resolution Windows .ico (32x32, 64x64, 128x128)
// using embedded PNG frames (supported by Windows Vista/7/10/11) with the Band 9 Companion
// Chrono Mint badge + microphone emblem. Pure stdlib, zero external assets required.
func BuildAppIconICO() ([]byte, error) {
	sizes := []int{32, 64, 128}
	frames := make([][]byte, 0, len(sizes))
	for _, sz := range sizes {
		img := renderAppIconFrame(sz)
		var buf bytes.Buffer
		if err := png.Encode(&buf, img); err != nil {
			return nil, err
		}
		frames = append(frames, buf.Bytes())
	}

	var out bytes.Buffer
	// ICONDIR header: reserved(0), type(1 = ICO), count
	_ = binary.Write(&out, binary.LittleEndian, uint16(0))
	_ = binary.Write(&out, binary.LittleEndian, uint16(1))
	_ = binary.Write(&out, binary.LittleEndian, uint16(len(frames)))

	offset := uint32(6 + 16*len(frames))
	for i, sz := range sizes {
		b := byte(sz)
		if sz >= 256 {
			b = 0
		}
		out.WriteByte(b) // width
		out.WriteByte(b) // height
		out.WriteByte(0) // palette count
		out.WriteByte(0) // reserved
		_ = binary.Write(&out, binary.LittleEndian, uint16(1))              // color planes
		_ = binary.Write(&out, binary.LittleEndian, uint16(32))             // bits per pixel
		_ = binary.Write(&out, binary.LittleEndian, uint32(len(frames[i]))) // bytes in resource
		_ = binary.Write(&out, binary.LittleEndian, offset)                 // image offset
		offset += uint32(len(frames[i]))
	}
	for _, frame := range frames {
		out.Write(frame)
	}
	return out.Bytes(), nil
}

func WriteAppIconICO(path string) error {
	data, err := BuildAppIconICO()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	if existing, err := os.ReadFile(path); err == nil && bytes.Equal(existing, data) {
		return nil
	}
	return os.WriteFile(path, data, 0o644)
}

func renderAppIconFrame(sz int) *image.NRGBA {
	img := image.NewNRGBA(image.Rect(0, 0, sz, sz))
	fSz := float64(sz)
	cx := (fSz - 1) / 2.0
	cy := (fSz - 1) / 2.0
	rOuter := fSz * 0.46
	rRingIn := fSz * 0.375

	bgDark := color.NRGBA{0x14, 0x1A, 0x21, 0xFF}
	bgInner := color.NRGBA{0x0C, 0x10, 0x15, 0xFF}
	mint := color.NRGBA{0x5C, 0xE0, 0x8C, 0xFF}
	gold := color.NRGBA{0xE3, 0xBC, 0x67, 0xFF}

	// Draw anti-aliased circular Chrono badge + centered microphone silhouette
	for y := 0; y < sz; y++ {
		for x := 0; x < sz; x++ {
			dx := float64(x) - cx
			dy := float64(y) - cy
			dist := math.Hypot(dx, dy)

			// Outer alpha coverage
			outerCov := clamp01(rOuter - dist + 0.6)
			if outerCov <= 0 {
				continue
			}

			// Base fill: mint ring on perimeter, dark dial inside
			ringCov := clamp01(dist - rRingIn + 0.5)
			col := blendNRGBA(bgInner, bgDark, clamp01((dist/(rRingIn+1))*0.8))
			col = blendNRGBA(col, mint, ringCov)

			// Normalized coordinates [-1, 1] inside dial
			nx := dx / rRingIn
			ny := dy / rRingIn

			// Microphone capsule (rounded vertical pill at center-top)
			capW := 0.22
			capTop := -0.44
			capBot := 0.04
			capY := math.Max(capTop, math.Min(capBot, ny))
			capDist := math.Hypot(nx, ny-capY)
			if capDist <= capW+0.04 {
				cov := clamp01((capW - capDist + 0.04) / 0.08)
				col = blendNRGBA(col, color.NRGBA{0xF0, 0xF5, 0xF2, 0xFF}, cov)
			}

			// Microphone U-cradle arc (lower semicircle around capsule)
			if ny >= -0.06 {
				arcDist := math.Abs(math.Hypot(nx, ny-0.02) - 0.36)
				if arcDist <= 0.085 {
					cov := clamp01((0.065 - arcDist + 0.02) / 0.04)
					col = blendNRGBA(col, gold, cov)
				}
			}

			// Stand stem + base
			if math.Abs(nx) <= 0.075 && ny >= 0.36 && ny <= 0.62 {
				col = gold
			}
			if math.Abs(nx) <= 0.28 && ny >= 0.57 && ny <= 0.67 {
				col = gold
			}

			col.A = uint8(math.Round(outerCov * 255.0))
			img.SetNRGBA(x, y, col)
		}
	}
	return img
}

func clamp01(v float64) float64 {
	if v < 0 {
		return 0
	}
	if v > 1 {
		return 1
	}
	return v
}

func blendNRGBA(a, b color.NRGBA, t float64) color.NRGBA {
	t = clamp01(t)
	return color.NRGBA{
		R: uint8(math.Round(float64(a.R)*(1-t) + float64(b.R)*t)),
		G: uint8(math.Round(float64(a.G)*(1-t) + float64(b.G)*t)),
		B: uint8(math.Round(float64(a.B)*(1-t) + float64(b.B)*t)),
		A: 0xFF,
	}
}

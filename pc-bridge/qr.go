package main

import (
	"fmt"
	"strings"
)

// Pure-Go ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level M, Versions 1..10).
// Zero external dependencies; renders crisp inline SVG with 4-module quiet zone for localhost pairing.

type qrSpec struct {
	version    int
	dataCodew  int // total data codewords across all blocks
	ecPerBlock int // EC codewords per block
	g1Blocks   int // number of blocks in group 1
	g1Data     int // data codewords per group 1 block
	g2Blocks   int // number of blocks in group 2
	g2Data     int // data codewords per group 2 block
	alignPos   []int
}

// ISO/IEC 18004 Table 9 (Error Correction Level M) + Table E.1 (alignment pattern centers)
var qrSpecsM = []qrSpec{
	{1, 16, 10, 1, 16, 0, 0, nil},
	{2, 28, 16, 1, 28, 0, 0, []int{6, 18}},
	{3, 44, 26, 1, 44, 0, 0, []int{6, 22}},
	{4, 64, 18, 2, 32, 0, 0, []int{6, 26}},
	{5, 86, 24, 2, 43, 0, 0, []int{6, 30}},
	{6, 108, 16, 4, 27, 0, 0, []int{6, 34}},
	{7, 124, 18, 4, 31, 0, 0, []int{6, 22, 38}},
	{8, 154, 22, 2, 38, 2, 39, []int{6, 24, 42}},
	{9, 182, 22, 3, 36, 2, 37, []int{6, 26, 46}},
	{10, 216, 26, 4, 43, 1, 44, []int{6, 28, 50}},
}

// Format information strings for EC Level M (00) + Masks 0..7 (15-bit BCH XOR 0x5412)
var qrFormatBitsM = [8]uint16{
	0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0,
}

// Version information strings for Versions 7..10 (18-bit Golay)
var qrVersionBits = map[int]uint32{
	7:  0x07C94,
	8:  0x085BC,
	9:  0x09A99,
	10: 0x0A4D3,
}

func gfMul(a, b byte) byte {
	var p byte
	for i := 0; i < 8; i++ {
		if (b & 1) != 0 {
			p ^= a
		}
		hi := (a & 0x80) != 0
		a <<= 1
		if hi {
			a ^= 0x1D // x^8 + x^4 + x^3 + x^2 + 1
		}
		b >>= 1
	}
	return p
}

func rsGeneratorPoly(degree int) []byte {
	poly := []byte{1}
	var root byte = 1
	for i := 0; i < degree; i++ {
		next := make([]byte, len(poly)+1)
		for j := range poly {
			next[j] ^= poly[j]
			next[j+1] ^= gfMul(poly[j], root)
		}
		poly = next
		root = gfMul(root, 2)
	}
	return poly
}

func rsRemainder(data []byte, ecLen int) []byte {
	gen := rsGeneratorPoly(ecLen)
	rem := make([]byte, ecLen)
	for _, b := range data {
		factor := b ^ rem[0]
		copy(rem, rem[1:])
		rem[ecLen-1] = 0
		for j := 0; j < ecLen; j++ {
			rem[j] ^= gfMul(gen[j+1], factor)
		}
	}
	return rem
}

type qrBitBuf struct {
	bits []byte // each byte 0 or 1
}

func (b *qrBitBuf) appendBits(val uint32, n int) {
	for i := n - 1; i >= 0; i-- {
		b.bits = append(b.bits, byte((val>>uint(i))&1))
	}
}

func EncodeQRMatrix(payload string) ([][]bool, error) {
	raw := []byte(payload)
	var spec *qrSpec
	for i := range qrSpecsM {
		s := &qrSpecsM[i]
		// Byte mode overhead: 4-bit mode + 8/16-bit char count
		countBits := 8
		if s.version >= 10 {
			countBits = 16
		}
		if 4+countBits+len(raw)*8 <= s.dataCodew*8 {
			spec = s
			break
		}
	}
	if spec == nil {
		return nil, fmt.Errorf("QR payload too long (%d bytes)", len(raw))
	}

	// 1. Build data bitstream (Byte mode = 0100)
	var bb qrBitBuf
	bb.appendBits(0b0100, 4)
	if spec.version >= 10 {
		bb.appendBits(uint32(len(raw)), 16)
	} else {
		bb.appendBits(uint32(len(raw)), 8)
	}
	for _, c := range raw {
		bb.appendBits(uint32(c), 8)
	}
	capBits := spec.dataCodew * 8
	term := capBits - len(bb.bits)
	if term > 4 {
		term = 4
	}
	bb.appendBits(0, term)
	for len(bb.bits)%8 != 0 {
		bb.bits = append(bb.bits, 0)
	}
	data := make([]byte, len(bb.bits)/8)
	for i := range data {
		var v byte
		for k := 0; k < 8; k++ {
			v = (v << 1) | bb.bits[i*8+k]
		}
		data[i] = v
	}
	padBytes := [2]byte{0xEC, 0x11}
	for p := 0; len(data) < spec.dataCodew; p++ {
		data = append(data, padBytes[p&1])
	}

	// 2. Split into RS blocks, compute EC, and interleave
	totalBlocks := spec.g1Blocks + spec.g2Blocks
	blocks := make([][]byte, totalBlocks)
	ecs := make([][]byte, totalBlocks)
	off := 0
	maxDataLen := 0
	for i := 0; i < totalBlocks; i++ {
		sz := spec.g1Data
		if i >= spec.g1Blocks {
			sz = spec.g2Data
		}
		blocks[i] = data[off : off+sz]
		ecs[i] = rsRemainder(blocks[i], spec.ecPerBlock)
		off += sz
		if sz > maxDataLen {
			maxDataLen = sz
		}
	}

	var codewords []byte
	for col := 0; col < maxDataLen; col++ {
		for b := 0; b < totalBlocks; b++ {
			if col < len(blocks[b]) {
				codewords = append(codewords, blocks[b][col])
			}
		}
	}
	for col := 0; col < spec.ecPerBlock; col++ {
		for b := 0; b < totalBlocks; b++ {
			codewords = append(codewords, ecs[b][col])
		}
	}

	// 3. Place function patterns on N x N grid
	n := spec.version*4 + 17
	grid := make([][]bool, n)
	isFunc := make([][]bool, n)
	for y := 0; y < n; y++ {
		grid[y] = make([]bool, n)
		isFunc[y] = make([]bool, n)
	}
	setFunc := func(x, y int, dark bool) {
		if x >= 0 && x < n && y >= 0 && y < n {
			grid[y][x] = dark
			isFunc[y][x] = true
		}
	}
	drawFinder := func(cx, cy int) {
		for dy := -4; dy <= 4; dy++ {
			for dx := -4; dx <= 4; dx++ {
				x, y := cx+dx, cy+dy
				if x < 0 || x >= n || y < 0 || y >= n {
					continue
				}
				dist := dx
				if dist < 0 {
					dist = -dist
				}
				ay := dy
				if ay < 0 {
					ay = -ay
				}
				if ay > dist {
					dist = ay
				}
				dark := dist != 2 && dist != 4
				setFunc(x, y, dark)
			}
		}
	}
	drawFinder(3, 3)
	drawFinder(n-4, 3)
	drawFinder(3, n-4)

	// Timing patterns
	for i := 0; i < n; i++ {
		if !isFunc[6][i] {
			setFunc(i, 6, i%2 == 0)
		}
		if !isFunc[i][6] {
			setFunc(6, i, i%2 == 0)
		}
	}

	// Alignment patterns
	for _, cy := range spec.alignPos {
		for _, cx := range spec.alignPos {
			if isFunc[cy][cx] {
				continue
			}
			for dy := -2; dy <= 2; dy++ {
				for dx := -2; dx <= 2; dx++ {
					ax, ay := dx, dy
					if ax < 0 {
						ax = -ax
					}
					if ay < 0 {
						ay = -ay
					}
					d := ax
					if ay > d {
						d = ay
					}
					setFunc(cx+dx, cy+dy, d != 1)
				}
			}
		}
	}

	// Reserve format info + dark module
	for i := 0; i <= 8; i++ {
		if i != 6 {
			isFunc[8][i] = true
			isFunc[i][8] = true
		}
	}
	for i := 0; i < 8; i++ {
		isFunc[8][n-1-i] = true
	}
	for i := 0; i < 7; i++ {
		isFunc[n-1-i][8] = true
	}
	setFunc(8, n-8, true) // fixed dark module

	// Version info (versions >= 7)
	if vbits, ok := qrVersionBits[spec.version]; ok {
		for i := 0; i < 18; i++ {
			bit := ((vbits >> uint(i)) & 1) != 0
			a := n - 11 + i%3
			b := i / 3
			setFunc(a, b, bit)
			setFunc(b, a, bit)
		}
	}

	// 4. Zig-zag place codewords
	bitIdx := 0
	totalBits := len(codewords) * 8
	for right := n - 1; right >= 1; right -= 2 {
		if right == 6 {
			right = 5
		}
		upward := ((right + 1) & 2) == 0
		for vert := 0; vert < n; vert++ {
			y := vert
			if upward {
				y = n - 1 - vert
			}
			for j := 0; j < 2; j++ {
				x := right - j
				if !isFunc[y][x] {
					dark := false
					if bitIdx < totalBits {
						dark = ((codewords[bitIdx/8] >> uint(7-(bitIdx%8))) & 1) != 0
					}
					grid[y][x] = dark
					bitIdx++
				}
			}
		}
	}

	// 5. Evaluate all 8 masks and pick lowest penalty
	bestMask := 0
	bestPenalty := int(^uint(0) >> 1)
	var bestGrid [][]bool
	for mask := 0; mask < 8; mask++ {
		cand := applyQRMask(grid, isFunc, mask)
		writeFormatBits(cand, qrFormatBitsM[mask])
		pen := qrPenalty(cand)
		if pen < bestPenalty {
			bestPenalty = pen
			bestMask = mask
			bestGrid = cand
		}
	}
	_ = bestMask
	return bestGrid, nil
}

func qrMaskBit(mask, x, y int) bool {
	switch mask {
	case 0:
		return (x+y)%2 == 0
	case 1:
		return y%2 == 0
	case 2:
		return x%3 == 0
	case 3:
		return (x+y)%3 == 0
	case 4:
		return (x/3+y/2)%2 == 0
	case 5:
		return (x*y)%2+(x*y)%3 == 0
	case 6:
		return ((x*y)%2+(x*y)%3)%2 == 0
	default:
		return ((x+y)%2+(x*y)%3)%2 == 0
	}
}

func applyQRMask(grid, isFunc [][]bool, mask int) [][]bool {
	n := len(grid)
	out := make([][]bool, n)
	for y := 0; y < n; y++ {
		out[y] = make([]bool, n)
		for x := 0; x < n; x++ {
			v := grid[y][x]
			if !isFunc[y][x] && qrMaskBit(mask, x, y) {
				v = !v
			}
			out[y][x] = v
		}
	}
	return out
}

func writeFormatBits(grid [][]bool, fmtBits uint16) {
	n := len(grid)
	bit := func(i int) bool { return ((fmtBits >> uint(i)) & 1) != 0 }
	// Copy 1: around top-left finder
	for i := 0; i <= 5; i++ {
		grid[8][i] = bit(14 - i)
	}
	grid[8][7] = bit(8)
	grid[8][8] = bit(7)
	grid[7][8] = bit(6)
	for i := 0; i <= 5; i++ {
		grid[5-i][8] = bit(5 - i)
	}
	// Copy 2: bottom-left & top-right
	for i := 0; i < 7; i++ {
		grid[n-1-i][8] = bit(14 - i)
	}
	for i := 0; i < 8; i++ {
		grid[8][n-8+i] = bit(7 - i)
	}
}

func qrPenalty(g [][]bool) int {
	n := len(g)
	pen := 0
	// Rule 1: adjacent modules in row/col with same color
	for y := 0; y < n; y++ {
		run := 1
		for x := 1; x < n; x++ {
			if g[y][x] == g[y][x-1] {
				run++
				if run == 5 {
					pen += 3
				} else if run > 5 {
					pen++
				}
			} else {
				run = 1
			}
		}
	}
	for x := 0; x < n; x++ {
		run := 1
		for y := 1; y < n; y++ {
			if g[y][x] == g[y-1][x] {
				run++
				if run == 5 {
					pen += 3
				} else if run > 5 {
					pen++
				}
			} else {
				run = 1
			}
		}
	}
	// Rule 2: 2x2 same-color blocks
	for y := 0; y < n-1; y++ {
		for x := 0; x < n-1; x++ {
			c := g[y][x]
			if g[y][x+1] == c && g[y+1][x] == c && g[y+1][x+1] == c {
				pen += 3
			}
		}
	}
	// Rule 4: dark ratio balance
	dark := 0
	for y := 0; y < n; y++ {
		for x := 0; x < n; x++ {
			if g[y][x] {
				dark++
			}
		}
	}
	pct := (dark * 100) / (n * n)
	diff := pct - 50
	if diff < 0 {
		diff = -diff
	}
	pen += (diff / 5) * 10
	return pen
}

func RenderQRSVG(payload string, pixelSize int) string {
	mat, err := EncodeQRMatrix(payload)
	if err != nil {
		return ""
	}
	n := len(mat)
	quiet := 4
	total := n + quiet*2
	var sb strings.Builder
	fmt.Fprintf(&sb, `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d" shape-rendering="crispEdges"><rect width="%d" height="%d" fill="#FFFFFF"/><path fill="#0A0D10" d="`, total, total, pixelSize, pixelSize, total, total)
	for y := 0; y < n; y++ {
		for x := 0; x < n; x++ {
			if mat[y][x] {
				fmt.Fprintf(&sb, "M%d,%dh1v1h-1z", x+quiet, y+quiet)
			}
		}
	}
	sb.WriteString(`"/></svg>`)
	return sb.String()
}

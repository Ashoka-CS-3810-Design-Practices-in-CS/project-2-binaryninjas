
export default function BookshelfIllustration() {
    return (
      <svg
        viewBox="0 0 700 220"
        xmlns="http://www.w3.org/2000/svg"
        width="100%"
        height="auto"
        role="img"
        aria-label="Minimal illustration of books arranged on a shelf"
      >
        {/* Books */}
        <g>
          <rect x="55" y="48" width="55" height="137" rx="9" fill="#FFF9F0" />
          <rect x="120" y="18" width="38" height="167" rx="9" fill="#4A1015" />
  
          <rect x="168" y="72" width="68" height="113" rx="9" fill="#F1E8D9" />
          <path d="M168 94 H236" stroke="#C9A66B" strokeWidth="2" />
  
          <rect x="247" y="35" width="45" height="150" rx="9" fill="#FFF9F0" />
          <path d="M247 60 H292" stroke="#C9A66B" strokeWidth="2" />
  
          <rect x="303" y="0" width="64" height="185" rx="9" fill="#4A1015" />
          <path d="M303 35 H367 M303 42 H367" stroke="#C9A66B" strokeWidth="2" />
  
          <rect x="378" y="63" width="36" height="122" rx="9" fill="#F1E8D9" />
          <path d="M378 85 H414" stroke="#C9A66B" strokeWidth="2" />
  
          <rect x="425" y="42" width="50" height="143" rx="9" fill="#B8873B" />
          <path d="M425 65 H475 M425 71 H475" stroke="#F1E8D9" strokeWidth="2" />
  
          <rect x="486" y="25" width="42" height="160" rx="9" fill="#FFF9F0" />
          <path d="M486 53 H528" stroke="#B8873B" strokeWidth="2" />
  
          <rect x="540" y="58" width="62" height="127" rx="9" fill="#F1E8D9" />
          <path d="M540 82 H602" stroke="#B8873B" strokeWidth="2" />
  
          <rect x="614" y="33" width="38" height="152" rx="9" fill="#4A1015" />
        </g>
  
        {/* Horizontal shelf */}
        <rect
          x="35"
          y="185"
          width="630"
          height="9"
          rx="4"
          fill="#E8D6BD"
        />
        <rect
          x="35"
          y="194"
          width="630"
          height="3"
          rx="1.5"
          fill="#B8873B"
          opacity="0.7"
        />
      </svg>
    );
  }